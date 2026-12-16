#include <stdio.h>
#include <stdlib.h>
#include <vorbis/vorbisfile.h>
#include <vorbis/vorbisenc.h>

int main(int argc, char **argv) {
  if (argc < 3) return 2;
  OggVorbis_File vf;
  if (ov_fopen(argv[1], &vf) < 0) return 1;
  vorbis_info *in_vi = ov_info(&vf, -1);
  if (!in_vi) { ov_clear(&vf); return 1; }
  FILE *fout = fopen(argv[2], "wb");
  if (!fout) { ov_clear(&vf); return 1; }
  vorbis_info vi; vorbis_comment vc; vorbis_dsp_state vd; vorbis_block vb;
  ogg_stream_state os; ogg_page og; ogg_packet op;
  vorbis_info_init(&vi);
  if (vorbis_encode_init_vbr(&vi, in_vi->channels, in_vi->rate, 0.2f) != 0) {
    fclose(fout); ov_clear(&vf); return 1;
  }
  vorbis_comment_init(&vc);
  vorbis_comment *source = ov_comment(&vf, -1);
  if (source) {
    for (int i = 0; i < source->comments; i++)
      vorbis_comment_add(&vc, source->user_comments[i]);
  }
  vorbis_analysis_init(&vd, &vi); vorbis_block_init(&vd, &vb);
  ogg_stream_init(&os, 0x4C4F4E41);
  ogg_packet h1, h2, h3;
  vorbis_analysis_headerout(&vd, &vc, &h1, &h2, &h3);
  ogg_stream_packetin(&os, &h1); ogg_stream_packetin(&os, &h2); ogg_stream_packetin(&os, &h3);
  while (ogg_stream_flush(&os, &og)) { fwrite(og.header, 1, og.header_len, fout); fwrite(og.body, 1, og.body_len, fout); }
  int eos = 0, sec = 0;
  while (!eos) {
    float **pcm = NULL; long samples = ov_read_float(&vf, &pcm, 4096, &sec);
    if (samples <= 0) vorbis_analysis_wrote(&vd, 0);
    else {
      float **buf = vorbis_analysis_buffer(&vd, samples);
      for (int c = 0; c < in_vi->channels; c++) for (long i = 0; i < samples; i++) buf[c][i] = pcm[c][i];
      vorbis_analysis_wrote(&vd, samples);
    }
    while (vorbis_analysis_blockout(&vd, &vb) == 1) {
      vorbis_analysis(&vb, NULL); vorbis_bitrate_addblock(&vb);
      while (vorbis_bitrate_flushpacket(&vd, &op)) {
        ogg_stream_packetin(&os, &op);
        while (!eos && ogg_stream_pageout(&os, &og)) {
          fwrite(og.header, 1, og.header_len, fout); fwrite(og.body, 1, og.body_len, fout);
          if (ogg_page_eos(&og)) eos = 1;
        }
      }
    }
  }
  ogg_stream_clear(&os); vorbis_block_clear(&vb); vorbis_dsp_clear(&vd);
  vorbis_comment_clear(&vc); vorbis_info_clear(&vi);
  fclose(fout); ov_clear(&vf);
  return 0;
}
