# LonaRPG Android Native Bridge (KGL2 C++ + Windows DLL shims + FPS)

module LonaKGLBridge
  def self.bmp(id)
    return nil if id.nil?
    obj = ObjectSpace._id2ref(id)
    obj.is_a?(Bitmap) ? obj : nil
  rescue RangeError, TypeError
    nil
  end

  def self.dispatch(func, args)
    return 0 unless defined?(KGLNative)
    case func
    when "kglVersion"            then KGLNative.version
    when "kglLoad"               then KGLNative.load
    when "kglBlank"              then (b = bmp(args[0])) ? KGLNative.blank(b) : 0
    when "kglClear"              then (b = bmp(args[0])) ? KGLNative.clear(b, args[1].to_i) : 0
    when "kglInvert"             then (b = bmp(args[0])) ? KGLNative.invert(b) : 0
    when "kglClone"              then (d = bmp(args[0]); s = bmp(args[1]); d && s ? KGLNative.clone(d, s) : 0)
    when "kglCompressAlpha"      then (b = bmp(args[0])) ? KGLNative.compress_alpha(b) : 0
    when "kglBindFramebuffer"    then (b = bmp(args[0])) ? KGLNative.bind_framebuffer(b) : 0
    when "kglUnbindFramebuffer"  then KGLNative.unbind_framebuffer
    when "kglClearFramebuffer"   then KGLNative.clear_framebuffer
    when "kglBindShadowbuffer"   then (b = bmp(args[0])) ? KGLNative.bind_shadowbuffer(b) : 0
    when "kglUnbindShadowbuffer" then KGLNative.unbind_shadowbuffer
    when "kglLightBlending"      then KGLNative.light_blending(args[0].to_i)
    when "kglSoftShadows"        then KGLNative.soft_shadows(args[0].to_i)
    when "kglLightShader"        then (b = bmp(args[0])) ? KGLNative.light_shader(b, args[1].to_i, args[2].to_i, args[3].to_i) : 0
    when "kglShadowShaderH"      then KGLNative.shadow_shader_h(args[0].to_i, args[1].to_i, args[2].to_i)
    when "kglShadowShaderV"      then KGLNative.shadow_shader_v(args[0].to_i, args[1].to_i, args[2].to_i)
    when "kglShadowShaderW"      then KGLNative.shadow_shader_w(args[0].to_i, args[1].to_i, args[2].to_i)
    else 0
    end
  end
end

class Win32API
  def initialize(dll, func, import = "", export = "L", calltype = :stdcall)
    @dll = dll.to_s
    @func = func.to_s
    @export = export.to_s.upcase
    @is_kgl = @dll.downcase.include?("kgl2")
  end

  def call(*args)
    return LonaKGLBridge.dispatch(@func, args) if @is_kgl
    case @func
    when "GetCommandLine"      then ""
    when "XInputGetState"      then 1167 # ERROR_DEVICE_NOT_CONNECTED
    when "GetSystemMetrics"    then (args[0] == 0 ? Graphics.width : Graphics.height)
    when "GetKeyboardLayout"   then 0x0409
    when "get_mouse_wheel"     then 0
    else
      @export == "P" ? "" : 0
    end
  end
  alias Call call
end

# Обновление текстуры освещения ровно 1 раз перед отрисовкой кадра
module Graphics
  class << self
    unless method_defined?(:lona_orig_update)
      alias lona_orig_update update
      def update
        KGLNative.flush if defined?(KGLNative)
        lona_orig_update
      end
    end
  end
end

# Очистка C++ кэша при освобождении Bitmap
class Bitmap
  unless method_defined?(:lona_orig_dispose)
    alias lona_orig_dispose dispose
    def dispose
      KGLNative.forget(self) if defined?(KGLNative)
      lona_orig_dispose
    end
  end
end
