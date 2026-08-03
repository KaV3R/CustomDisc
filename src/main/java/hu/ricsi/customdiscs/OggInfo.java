package hu.ricsi.customdiscs;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;

/**
 * Ogg Vorbis fejlec-olvaso: csatornaszam, mintavetel es hossz.
 * A hossz azert kell, mert a jukebox_song "length_in_seconds" ertekenek egyeznie kell a zenevel,
 * kulonben a jukebox tul hamar all le vagy sokaig ures marad.
 */
record OggInfo(int channels, int sampleRate, double seconds) {

    private static final int MAX_TAIL = 128 * 1024;

    static OggInfo read(Path file) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
            long size = raf.length();
            if (size < 58) {
                throw new IOException("tul rovid fajl ahhoz, hogy Ogg legyen");
            }

            // --- elso lap: Vorbis identification header ---
            byte[] head = new byte[Math.min(1024, (int) Math.min(size, Integer.MAX_VALUE))];
            raf.seek(0);
            raf.readFully(head);
            if (!(head[0] == 'O' && head[1] == 'g' && head[2] == 'g' && head[3] == 'S')) {
                throw new IOException("nem Ogg fajl (hianyzik az OggS magic)");
            }
            int segments = head[26] & 0xFF;
            int payload = 27 + segments;
            if (payload + 16 > head.length) {
                throw new IOException("serult Ogg fejlec");
            }
            if (head[payload] != 1 || head[payload + 1] != 'v' || head[payload + 2] != 'o'
                    || head[payload + 3] != 'r' || head[payload + 4] != 'b') {
                throw new IOException("nem Vorbis stream (a Minecraft csak Ogg Vorbis-t tud)");
            }
            int channels = head[payload + 11] & 0xFF;
            int sampleRate = ByteBuffer.wrap(head, payload + 12, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
            if (sampleRate <= 0) {
                throw new IOException("ervenytelen mintavetel");
            }

            // --- utolso lap: granule position = osszes minta ---
            int tailLength = (int) Math.min(MAX_TAIL, size);
            byte[] tail = new byte[tailLength];
            raf.seek(size - tailLength);
            raf.readFully(tail);

            long granule = -1;
            for (int i = tailLength - 27; i >= 0; i--) {
                if (tail[i] == 'O' && tail[i + 1] == 'g' && tail[i + 2] == 'g' && tail[i + 3] == 'S') {
                    granule = ByteBuffer.wrap(tail, i + 6, 8).order(ByteOrder.LITTLE_ENDIAN).getLong();
                    break;
                }
            }
            if (granule < 0) {
                throw new IOException("nem talalhato Ogg lap a fajl vegen");
            }
            return new OggInfo(channels, sampleRate, (double) granule / (double) sampleRate);
        }
    }
}
