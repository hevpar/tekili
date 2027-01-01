#ifndef TEKILI_AMRWB_H
#define TEKILI_AMRWB_H
/* Stable C interfaces from vo-amrwbenc/enc_if.h and opencore-amr/amrwb/dec_if.h. */
void *E_IF_init(void);
int E_IF_encode(void *, int mode, const short *pcm, unsigned char *packet, int dtx);
void E_IF_exit(void *);
void *D_IF_init(void);
void D_IF_decode(void *, const unsigned char *packet, short *pcm, int bad_frame);
void D_IF_exit(void *);
#endif
