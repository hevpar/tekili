#include "../ios/BetelNative/betel_amrwb.h"
#include <assert.h>
#include <math.h>
#include <stdio.h>
#include <stdint.h>

/* Input: raw Pixel MediaCodec mode-4 storage records (no AMR file header).
 * Output: independently encoded 660 Hz vector for the device's decoder. */
int main(int argc, char **argv) {
    assert(argc == 3);
    FILE *in = fopen(argv[1], "rb"), *out = fopen(argv[2], "wb");
    void *decoder = D_IF_init(), *encoder = E_IF_init();
    assert(in && out && decoder && encoder);
    int crossings = 0, samples = 0;
    short previous = 0;
    for (int frame = 0; frame < 50; frame++) {
        unsigned char packet[64] = {0};
        short pcm[320];
        assert(fread(packet, 1, 41, in) == 41 && packet[0] == 0x24);
        D_IF_decode(decoder, packet, pcm, 0);
        for (int i = 0; i < 320; i++) {
            if (frame >= 5) { crossings += previous < 0 && pcm[i] >= 0; samples++; }
            previous = pcm[i];
            pcm[i] = (short)(12000 * sin(2 * 3.141592653589793 * 660 * (frame * 320 + i) / 16000));
        }
        assert(E_IF_encode(encoder, 4, pcm, packet, 0) == 41 && packet[0] == 0x24);
        assert(fwrite(packet, 1, 41, out) == 41);
    }
    double frequency = crossings * 16000.0 / samples;
    assert(fgetc(in) == EOF && fabs(frequency - 440) < 20);
    assert(fclose(in) == 0 && fclose(out) == 0);
    D_IF_exit(decoder); E_IF_exit(encoder);
    printf("Pixel -> OpenCORE %.1f Hz; VisualOn -> device fixture 50 frames at 660 Hz\n", frequency);
}
