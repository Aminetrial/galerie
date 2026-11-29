package com.galerie.app;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Coupe sans perte : les images compressées sont recopiées telles quelles (pas de nouvelle compression).
 * Conséquence : la coupe commence à l'image clé la plus proche AVANT le début demandé (en général 0 à 3 s plus tôt).
 */
public final class Trimmer {
    private Trimmer() { }

    public interface Progress {
        void percent(int p);
        boolean cancelled();
    }

    /** Résultat : début réel de la vidéo coupée (ms, dans la vidéo d'origine). */
    public static long cut(String srcPath, File out, long startMs, long endMs, Progress pr) throws IOException {
        MediaExtractor ex = new MediaExtractor();
        MediaMuxer mux = null;
        boolean started = false;
        try {
            ex.setDataSource(srcPath);
            final int n = ex.getTrackCount();
            final int[] outIdx = new int[n];
            final boolean[] isVideo = new boolean[n];
            int bufSize = 4 << 20;
            boolean hasVideo = false;
            int mapped = 0;
            mux = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            for (int i = 0; i < n; i++) {
                outIdx[i] = -1;
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime == null) continue;
                boolean v = mime.startsWith("video/"), a = mime.startsWith("audio/");
                if (!v && !a) continue;
                if (v && hasVideo) continue; // une seule piste vidéo
                outIdx[i] = mux.addTrack(f);
                isVideo[i] = v;
                if (v) hasVideo = true;
                mapped++;
                if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    bufSize = Math.max(bufSize, f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE));
                }
            }
            if (mapped == 0) throw new IOException("aucune piste");

            int rot = 0;
            MediaMetadataRetriever mmr = new MediaMetadataRetriever();
            try {
                mmr.setDataSource(srcPath);
                String rs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
                if (rs != null) rot = Integer.parseInt(rs.trim());
            } catch (Exception ignored) {
            } finally {
                try { mmr.release(); } catch (Exception ignored) { }
            }
            mux.setOrientationHint(rot);

            final long startUs = startMs * 1000L, endUs = endMs * 1000L;
            long base = startUs;
            // 1) trouver l'image clé de départ avec la piste vidéo seule
            if (hasVideo) {
                for (int i = 0; i < n; i++) if (outIdx[i] >= 0 && isVideo[i]) ex.selectTrack(i);
                ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                long t = ex.getSampleTime();
                if (t >= 0) base = t;
            }
            // 2) ajouter les pistes audio et se placer au même endroit pour tout garder synchronisé
            for (int i = 0; i < n; i++) if (outIdx[i] >= 0 && !isVideo[i]) ex.selectTrack(i);
            ex.seekTo(base, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);

            mux.start();
            started = true;

            ByteBuffer buf = ByteBuffer.allocate(bufSize);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            final boolean[] done = new boolean[n];
            int active = mapped;
            long span = Math.max(1, endUs - base);
            int lastPct = -1;
            long written = 0;
            while (active > 0) {
                if (pr != null && pr.cancelled()) throw new IOException("annulé");
                int ti = ex.getSampleTrackIndex();
                if (ti < 0) break;
                long t = ex.getSampleTime();
                if (done[ti] || outIdx[ti] < 0) {
                    if (!ex.advance()) break;
                    continue;
                }
                if (t > endUs) {
                    done[ti] = true;
                    active--;
                    if (!ex.advance()) break;
                    continue;
                }
                buf.clear();
                int size = ex.readSampleData(buf, 0);
                if (size < 0) break;
                info.set(0, size, Math.max(0L, t - base),
                        (ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                mux.writeSampleData(outIdx[ti], buf, info);
                written++;
                if (pr != null && isVideo[ti]) {
                    int pct = (int) Math.min(99, Math.max(0, (t - base) * 100L / span));
                    if (pct != lastPct) { lastPct = pct; pr.percent(pct); }
                }
                if (!ex.advance()) break;
            }
            if (written == 0) throw new IOException("rien à écrire");
            started = false;
            mux.stop();
            if (pr != null) pr.percent(100);
            return base / 1000L;
        } catch (RuntimeException e) {
            throw new IOException("format non pris en charge", e);
        } finally {
            try { ex.release(); } catch (Exception ignored) { }
            if (mux != null) {
                try { if (started) mux.stop(); } catch (Exception ignored) { }
                try { mux.release(); } catch (Exception ignored) { }
            }
        }
    }
}
