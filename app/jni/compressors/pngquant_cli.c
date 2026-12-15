#include <stdio.h>
#include <stdlib.h>
#include <sys/stat.h>
#include "lodepng.h"
#include "libimagequant-2.18.0/libimagequant.h"

int main(int argc, char **argv) {
  if (argc < 3) return 2;
  struct stat st;
  if (stat(argv[1], &st) != 0 || st.st_size <= 0) return 1;
  unsigned char *rgba = NULL; unsigned w = 0, h = 0;
  if (lodepng_decode32_file(&rgba, &w, &h, argv[1]) != 0) return 1;
  liq_attr *attr = liq_attr_create();
  liq_set_quality(attr, 65, 85); liq_set_speed(attr, 3);
  liq_image *img = liq_image_create_rgba(attr, rgba, w, h, 0);
  liq_result *res = NULL;
  if (liq_image_quantize(img, attr, &res) != LIQ_OK) {
    liq_image_destroy(img); liq_attr_destroy(attr); free(rgba); return 1;
  }
  liq_set_dithering_level(res, 1.0f);
  size_t px = (size_t)w * (size_t)h;
  unsigned char *idx = (unsigned char *)malloc(px);
  liq_write_remapped_image(res, img, idx, px);
  const liq_palette *pal = liq_get_palette(res);
  LodePNGState state; lodepng_state_init(&state);
  state.info_raw.colortype = LCT_PALETTE; state.info_raw.bitdepth = 8;
  state.info_png.color.colortype = LCT_PALETTE; state.info_png.color.bitdepth = 8;
  state.encoder.auto_convert = 0;
  for (unsigned i = 0; i < pal->count; i++) {
    lodepng_palette_add(&state.info_png.color, pal->entries[i].r, pal->entries[i].g, pal->entries[i].b, pal->entries[i].a);
    lodepng_palette_add(&state.info_raw, pal->entries[i].r, pal->entries[i].g, pal->entries[i].b, pal->entries[i].a);
  }
  unsigned char *out_buf = NULL; size_t out_sz = 0;
  int rc = 1;
  if (lodepng_encode(&out_buf, &out_sz, idx, w, h, &state) == 0 && out_sz > 0 && (long)out_sz < st.st_size) {
    if (lodepng_save_file(out_buf, out_sz, argv[2]) == 0) rc = 0;
  }
  free(out_buf); lodepng_state_cleanup(&state); free(idx);
  liq_result_destroy(res); liq_image_destroy(img); liq_attr_destroy(attr); free(rgba);
  return rc;
}
