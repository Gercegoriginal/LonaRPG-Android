#include "bitmap.h"
#include "binding-types.h"
#include "binding-util.h"

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <unordered_map>
#include <vector>

namespace {

struct PixelBuf {
    int w = 0;
    int h = 0;
    std::vector<uint8_t> data;
};

std::unordered_map<Bitmap *, PixelBuf> g_cache;
Bitmap *g_fb = nullptr;
Bitmap *g_sb = nullptr;
bool g_fbDirty = false;
bool g_lightBlending = false;
bool g_softShadows = true;

PixelBuf &ensureBuf(Bitmap *b, bool fetchFromGL) {
    PixelBuf &buf = g_cache[b];
    int w = b->width();
    int h = b->height();
    size_t need = static_cast<size_t>(w) * static_cast<size_t>(h) * 4;
    if (buf.w != w || buf.h != h || buf.data.size() != need) {
        buf.w = w;
        buf.h = h;
        buf.data.assign(need, 0);
        if (fetchFromGL && need > 0) {
            b->getRaw(buf.data.data(), static_cast<int>(need));
        }
    }
    return buf;
}

void flushFramebuffer() {
    if (!g_fb || !g_fbDirty) return;
    if (g_fb->isDisposed()) {
        g_cache.erase(g_fb);
        g_fb = nullptr;
        g_fbDirty = false;
        return;
    }
    auto it = g_cache.find(g_fb);
    if (it != g_cache.end() && !it->second.data.empty()) {
        g_fb->replaceRaw(it->second.data.data(), static_cast<int>(it->second.data.size()));
    }
    g_fbDirty = false;
}

void pruneDisposed() {
    for (auto it = g_cache.begin(); it != g_cache.end(); ) {
        if (it->first == nullptr) {
            it = g_cache.erase(it);
        } else {
            ++it;
        }
    }
}

void darkenPixel(uint8_t *px, float factor) {
    if (factor <= 0.0f) {
        px[0] = 0;
        px[1] = 0;
        px[2] = 0;
    } else if (factor < 1.0f) {
        px[0] = static_cast<uint8_t>(px[0] * factor);
        px[1] = static_cast<uint8_t>(px[1] * factor);
        px[2] = static_cast<uint8_t>(px[2] * factor);
    }
}

void castHorizontal(PixelBuf &sb, int x1, int x2, int y) {
    if (x1 > x2) std::swap(x1, x2);
    const int w = sb.w;
    const int h = sb.h;
    const double cx = w * 0.5;
    const double cy = h * 0.5;
    const double dy = y - cy;
    if (std::fabs(dy) < 0.5) return;

    const int yStart = (dy > 0) ? std::max(0, y) : std::min(h - 1, y);
    const int yEnd   = (dy > 0) ? (h - 1) : 0;
    const int step   = (dy > 0) ? 1 : -1;
    const int feather = g_softShadows ? 5 : 0;

    for (int py = yStart; (step > 0) ? (py <= yEnd) : (py >= yEnd); py += step) {
        const double t = (py - cy) / dy;
        if (t < 1.0) continue;
        double sx1 = cx + (x1 - cx) * t;
        double sx2 = cx + (x2 - cx) * t;
        if (sx1 > sx2) std::swap(sx1, sx2);

        int ix1 = std::max(0, static_cast<int>(std::floor(sx1)) - feather);
        int ix2 = std::min(w - 1, static_cast<int>(std::ceil(sx2)) + feather);
        uint8_t *row = sb.data.data() + static_cast<size_t>(py) * w * 4;

        for (int px = ix1; px <= ix2; ++px) {
            if (px >= sx1 && px <= sx2) {
                darkenPixel(row + px * 4, 0.0f);
            } else if (feather > 0) {
                double dist = (px < sx1) ? (sx1 - px) : (px - sx2);
                float f = static_cast<float>(dist / (feather + 1));
                darkenPixel(row + px * 4, f);
            }
        }
    }
}

void castVertical(PixelBuf &sb, int y1, int y2, int x) {
    if (y1 > y2) std::swap(y1, y2);
    const int w = sb.w;
    const int h = sb.h;
    const double cx = w * 0.5;
    const double cy = h * 0.5;
    const double dx = x - cx;
    if (std::fabs(dx) < 0.5) return;

    const int xStart = (dx > 0) ? std::max(0, x) : std::min(w - 1, x);
    const int xEnd   = (dx > 0) ? (w - 1) : 0;
    const int step   = (dx > 0) ? 1 : -1;
    const int feather = g_softShadows ? 5 : 0;

    for (int px = xStart; (step > 0) ? (px <= xEnd) : (px >= xEnd); px += step) {
        const double t = (px - cx) / dx;
        if (t < 1.0) continue;
        double sy1 = cy + (y1 - cy) * t;
        double sy2 = cy + (y2 - cy) * t;
        if (sy1 > sy2) std::swap(sy1, sy2);

        int iy1 = std::max(0, static_cast<int>(std::floor(sy1)) - feather);
        int iy2 = std::min(h - 1, static_cast<int>(std::ceil(sy2)) + feather);

        for (int py = iy1; py <= iy2; ++py) {
            uint8_t *p = sb.data.data() + (static_cast<size_t>(py) * w + px) * 4;
            if (py >= sy1 && py <= sy2) {
                darkenPixel(p, 0.0f);
            } else if (feather > 0) {
                double dist = (py < sy1) ? (sy1 - py) : (py - sy2);
                float f = static_cast<float>(dist / (feather + 1));
                darkenPixel(p, f);
            }
        }
    }
}

Bitmap *getBmp(VALUE obj) {
    if (NIL_P(obj)) return nullptr;
    Bitmap *b = getPrivateDataCheck<Bitmap>(obj, BitmapType);
    if (!b || b->isDisposed()) return nullptr;
    return b;
}

} // namespace

RB_METHOD(kglVersion) {
    RB_UNUSED_PARAM;
    return INT2FIX(200);
}

RB_METHOD(kglLoad) {
    RB_UNUSED_PARAM;
    g_cache.clear();
    g_fb = nullptr;
    g_sb = nullptr;
    g_fbDirty = false;
    return INT2FIX(1);
}

RB_METHOD(kglBlank) {
    RB_UNUSED_PARAM;
    VALUE bmpObj;
    rb_get_args(argc, argv, "o", &bmpObj RB_ARG_END);
    Bitmap *b = getBmp(bmpObj);
    if (!b) return INT2FIX(0);
    PixelBuf &buf = ensureBuf(b, false);
    std::memset(buf.data.data(), 0, buf.data.size());
    if (b == g_fb) g_fbDirty = true;
    else b->replaceRaw(buf.data.data(), static_cast<int>(buf.data.size()));
    return INT2FIX(1);
}

RB_METHOD(kglClear) {
    RB_UNUSED_PARAM;
    VALUE bmpObj;
    int bgra;
    rb_get_args(argc, argv, "oi", &bmpObj, &bgra RB_ARG_END);
    Bitmap *b = getBmp(bmpObj);
    if (!b) return INT2FIX(0);

    uint32_t c = static_cast<uint32_t>(bgra);
    uint8_t cb = static_cast<uint8_t>(c & 0xFF);
    uint8_t cg = static_cast<uint8_t>((c >> 8) & 0xFF);
    uint8_t cr = static_cast<uint8_t>((c >> 16) & 0xFF);
    uint8_t ca = static_cast<uint8_t>((c >> 24) & 0xFF);
    if (ca == 0) ca = 255;

    PixelBuf &buf = ensureBuf(b, false);
    uint8_t *d = buf.data.data();
    size_t count = static_cast<size_t>(buf.w) * static_cast<size_t>(buf.h);
    for (size_t i = 0; i < count; ++i) {
        d[i * 4 + 0] = cr;
        d[i * 4 + 1] = cg;
        d[i * 4 + 2] = cb;
        d[i * 4 + 3] = ca;
    }
    g_fb = b;
    g_fbDirty = true;
    return INT2FIX(1);
}

RB_METHOD(kglInvert) {
    RB_UNUSED_PARAM;
    VALUE bmpObj;
    rb_get_args(argc, argv, "o", &bmpObj RB_ARG_END);
    Bitmap *b = getBmp(bmpObj);
    if (!b) return INT2FIX(0);
    PixelBuf &buf = ensureBuf(b, true);
    uint8_t *d = buf.data.data();
    for (size_t i = 0; i < buf.data.size(); i += 4) {
        d[i + 0] = 255 - d[i + 0];
        d[i + 1] = 255 - d[i + 1];
        d[i + 2] = 255 - d[i + 2];
    }
    if (b == g_fb) g_fbDirty = true;
    else b->replaceRaw(buf.data.data(), static_cast<int>(buf.data.size()));
    return INT2FIX(1);
}

RB_METHOD(kglClone) {
    RB_UNUSED_PARAM;
    VALUE dstObj, srcObj;
    rb_get_args(argc, argv, "oo", &dstObj, &srcObj RB_ARG_END);
    Bitmap *dst = getBmp(dstObj);
    Bitmap *src = getBmp(srcObj);
    if (!dst || !src) return INT2FIX(0);

    PixelBuf &sbuf = ensureBuf(src, true);
    PixelBuf &dbuf = ensureBuf(dst, false);
    if (sbuf.data.size() == dbuf.data.size()) {
        memcpy(dbuf.data.data(), sbuf.data.data(), sbuf.data.size());
    }
    return INT2FIX(1);
}

RB_METHOD(kglCompressAlpha) {
    RB_UNUSED_PARAM;
    VALUE bmpObj;
    rb_get_args(argc, argv, "o", &bmpObj RB_ARG_END);
    Bitmap *b = getBmp(bmpObj);
    if (!b) return INT2FIX(0);

    PixelBuf &buf = ensureBuf(b, true);
    uint8_t *d = buf.data.data();
    bool hasRgb = false;
    for (size_t i = 0; i < buf.data.size(); i += 4) {
        if (d[i + 0] | d[i + 1] | d[i + 2]) {
            hasRgb = true;
            break;
        }
    }
    if (!hasRgb) {
        for (size_t i = 0; i < buf.data.size(); i += 4) {
            uint8_t a = d[i + 3];
            d[i + 0] = a;
            d[i + 1] = a;
            d[i + 2] = a;
            d[i + 3] = 255;
        }
    } else {
        for (size_t i = 0; i < buf.data.size(); i += 4) {
            uint32_t a = d[i + 3];
            d[i + 0] = static_cast<uint8_t>((d[i + 0] * a) / 255);
            d[i + 1] = static_cast<uint8_t>((d[i + 1] * a) / 255);
            d[i + 2] = static_cast<uint8_t>((d[i + 2] * a) / 255);
            d[i + 3] = 255;
        }
    }
    return INT2FIX(1);
}

RB_METHOD(kglBindFramebuffer) {
    RB_UNUSED_PARAM;
    VALUE bmpObj;
    rb_get_args(argc, argv, "o", &bmpObj RB_ARG_END);
    Bitmap *b = getBmp(bmpObj);
    if (!b) return INT2FIX(0);
    if (g_fb && g_fb != b) flushFramebuffer();
    g_fb = b;
    ensureBuf(b, false);
    return INT2FIX(1);
}

RB_METHOD(kglUnbindFramebuffer) {
    RB_UNUSED_PARAM;
    flushFramebuffer();
    g_fb = nullptr;
    return INT2FIX(1);
}

RB_METHOD(kglClearFramebuffer) {
    RB_UNUSED_PARAM;
    if (g_fb && !g_fb->isDisposed()) {
        PixelBuf &buf = ensureBuf(g_fb, false);
        std::memset(buf.data.data(), 0, buf.data.size());
        g_fbDirty = true;
    }
    return INT2FIX(1);
}

RB_METHOD(kglBindShadowbuffer) {
    RB_UNUSED_PARAM;
    VALUE bmpObj;
    rb_get_args(argc, argv, "o", &bmpObj RB_ARG_END);
    Bitmap *b = getBmp(bmpObj);
    if (!b) return INT2FIX(0);
    g_sb = b;
    ensureBuf(b, true);
    return INT2FIX(1);
}

RB_METHOD(kglUnbindShadowbuffer) {
    RB_UNUSED_PARAM;
    g_sb = nullptr;
    return INT2FIX(1);
}

RB_METHOD(kglLightBlending) {
    RB_UNUSED_PARAM;
    int v;
    rb_get_args(argc, argv, "i", &v RB_ARG_END);
    g_lightBlending = (v != 0);
    return INT2FIX(1);
}

RB_METHOD(kglSoftShadows) {
    RB_UNUSED_PARAM;
    int v;
    rb_get_args(argc, argv, "i", &v RB_ARG_END);
    g_softShadows = (v != 0);
    return INT2FIX(1);
}

RB_METHOD(kglLightShader) {
    RB_UNUSED_PARAM;
    VALUE lightObj;
    int tx, ty, opacity;
    rb_get_args(argc, argv, "oiii", &lightObj, &tx, &ty, &opacity RB_ARG_END);
    if (!g_fb || g_fb->isDisposed() || opacity <= 0) return INT2FIX(0);
    Bitmap *light = getBmp(lightObj);
    if (!light) return INT2FIX(0);

    if (opacity > 255) opacity = 255;
    PixelBuf &fb = ensureBuf(g_fb, false);
    PixelBuf &lb = ensureBuf(light, true);

    const int x0 = std::max(0, tx);
    const int y0 = std::max(0, ty);
    const int x1 = std::min(fb.w, tx + lb.w);
    const int y1 = std::min(fb.h, ty + lb.h);
    if (x0 >= x1 || y0 >= y1) return INT2FIX(1);

    const uint32_t op = static_cast<uint32_t>(opacity);
    for (int y = y0; y < y1; ++y) {
        uint8_t *dst = fb.data.data() + (static_cast<size_t>(y) * fb.w + x0) * 4;
        const uint8_t *src = lb.data.data() + (static_cast<size_t>(y - ty) * lb.w + (x0 - tx)) * 4;
        const int span = x1 - x0;
        if (!g_lightBlending) {
            for (int i = 0; i < span; ++i) {
                uint32_t sr = (src[0] * op) >> 8;
                uint32_t sg = (src[1] * op) >> 8;
                uint32_t sb = (src[2] * op) >> 8;
                dst[0] = (dst[0] > sr) ? static_cast<uint8_t>(dst[0] - sr) : 0;
                dst[1] = (dst[1] > sg) ? static_cast<uint8_t>(dst[1] - sg) : 0;
                dst[2] = (dst[2] > sb) ? static_cast<uint8_t>(dst[2] - sb) : 0;
                dst += 4;
                src += 4;
            }
        } else {
            for (int i = 0; i < span; ++i) {
                uint32_t sr = (src[0] * op) >> 8;
                uint32_t sg = (src[1] * op) >> 8;
                uint32_t sb = (src[2] * op) >> 8;
                dst[0] = static_cast<uint8_t>((dst[0] * (255 - sr)) / 255);
                dst[1] = static_cast<uint8_t>((dst[1] * (255 - sg)) / 255);
                dst[2] = static_cast<uint8_t>((dst[2] * (255 - sb)) / 255);
                dst += 4;
                src += 4;
            }
        }
    }
    g_fbDirty = true;
    return INT2FIX(1);
}

RB_METHOD(kglShadowShaderH) {
    RB_UNUSED_PARAM;
    int x1, x2, y;
    rb_get_args(argc, argv, "iii", &x1, &x2, &y RB_ARG_END);
    if (!g_sb || g_sb->isDisposed()) return INT2FIX(0);
    castHorizontal(ensureBuf(g_sb, true), x1, x2, y);
    return INT2FIX(1);
}

RB_METHOD(kglShadowShaderV) {
    RB_UNUSED_PARAM;
    int y1, y2, x;
    rb_get_args(argc, argv, "iii", &y1, &y2, &x RB_ARG_END);
    if (!g_sb || g_sb->isDisposed()) return INT2FIX(0);
    castVertical(ensureBuf(g_sb, true), y1, y2, x);
    return INT2FIX(1);
}

RB_METHOD(kglShadowShaderW) {
    RB_UNUSED_PARAM;
    int y1, y2, x;
    rb_get_args(argc, argv, "iii", &y1, &y2, &x RB_ARG_END);
    if (!g_sb || g_sb->isDisposed()) return INT2FIX(0);
    castVertical(ensureBuf(g_sb, true), y1, y2, x);
    return INT2FIX(1);
}

RB_METHOD(kglFlush) {
    RB_UNUSED_PARAM;
    flushFramebuffer();
    return Qnil;
}

RB_METHOD(kglForget) {
    RB_UNUSED_PARAM;
    VALUE bmpObj;
    rb_get_args(argc, argv, "o", &bmpObj RB_ARG_END);
    if (!NIL_P(bmpObj)) {
        Bitmap *b = getPrivateDataCheck<Bitmap>(bmpObj, BitmapType);
        if (b) {
            if (g_fb == b) { g_fb = nullptr; g_fbDirty = false; }
            if (g_sb == b) g_sb = nullptr;
            g_cache.erase(b);
        }
    }
    return Qnil;
}

void kgl2BindingInit() {
    pruneDisposed();
    VALUE mod = rb_define_module("KGLNative");
    _rb_define_module_function(mod, "version", kglVersion);
    _rb_define_module_function(mod, "load", kglLoad);
    _rb_define_module_function(mod, "blank", kglBlank);
    _rb_define_module_function(mod, "clear", kglClear);
    _rb_define_module_function(mod, "invert", kglInvert);
    _rb_define_module_function(mod, "clone", kglClone);
    _rb_define_module_function(mod, "compress_alpha", kglCompressAlpha);
    _rb_define_module_function(mod, "bind_framebuffer", kglBindFramebuffer);
    _rb_define_module_function(mod, "unbind_framebuffer", kglUnbindFramebuffer);
    _rb_define_module_function(mod, "clear_framebuffer", kglClearFramebuffer);
    _rb_define_module_function(mod, "bind_shadowbuffer", kglBindShadowbuffer);
    _rb_define_module_function(mod, "unbind_shadowbuffer", kglUnbindShadowbuffer);
    _rb_define_module_function(mod, "light_blending", kglLightBlending);
    _rb_define_module_function(mod, "soft_shadows", kglSoftShadows);
    _rb_define_module_function(mod, "light_shader", kglLightShader);
    _rb_define_module_function(mod, "shadow_shader_h", kglShadowShaderH);
    _rb_define_module_function(mod, "shadow_shader_v", kglShadowShaderV);
    _rb_define_module_function(mod, "shadow_shader_w", kglShadowShaderW);
    _rb_define_module_function(mod, "flush", kglFlush);
    _rb_define_module_function(mod, "forget", kglForget);
}
