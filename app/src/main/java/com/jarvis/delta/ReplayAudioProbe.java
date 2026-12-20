package com.jarvis.delta;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.SystemClock;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Read a bounded interval of an explicitly selected recording. No capture or network. */
final class ReplayAudioProbe {
    static final long WINDOW_US = 12_000_000L;

    static final class Result {
        final int rate, channels;
        final long frames;
        final double leftRms, rightRms;
        Result(int rate, int channels, long frames, double leftRms, double rightRms) {
            this.rate = rate; this.channels = channels; this.frames = frames;
            this.leftRms = leftRms; this.rightRms = rightRms;
        }
    }

    static Result read(Context context, Uri uri, long requestedUs) throws IOException, InterruptedException {
        MediaExtractor source = new MediaExtractor();
        MediaCodec codec = null;
        try {
            source.setDataSource(context, uri, null);
            MediaFormat media = null;
            int audio = -1;
            for (int i = 0; i < source.getTrackCount(); i++) {
                MediaFormat format = source.getTrackFormat(i);
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) { media = format; audio = i; break; }
            }
            if (media == null) return null;
            long startUs = Math.max(0, requestedUs), endUs = startUs + WINDOW_US;
            source.selectTrack(audio);
            source.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            codec = MediaCodec.createDecoderByType(media.getString(MediaFormat.KEY_MIME));
            codec.configure(media, null, null, 0);
            codec.start();

            int rate = media.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int channels = media.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            int encoding = AudioFormat.ENCODING_PCM_16BIT;
            long frames = 0;
            boolean inputDone = false, outputDone = false;
            double left = 0, right = 0;
            final long expires = SystemClock.elapsedRealtime() + 9000;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (!outputDone) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                if (SystemClock.elapsedRealtime() > expires) throw new IOException("Audio decode timed out");
                if (!inputDone) {
                    int index = codec.dequeueInputBuffer(2000);
                    if (index >= 0) {
                        ByteBuffer input = codec.getInputBuffer(index);
                        if (input == null) throw new IOException("No audio input buffer");
                        input.clear();
                        long time = source.getSampleTime();
                        // AAC can begin with a negative codec-priming timestamp. EOS is the
                        // absence of a selected sample, not the sign of its timestamp.
                        int size = (source.getSampleTrackIndex() < 0 || time > endUs)
                                ? -1 : source.readSampleData(input, 0);
                        if (size < 0) {
                            codec.queueInputBuffer(index, 0, 0, Math.max(0, time), MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(index, 0, size, time, 0);
                            source.advance();
                        }
                    }
                }
                int output = codec.dequeueOutputBuffer(info, 5000);
                if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat format = codec.getOutputFormat();
                    int nextRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    int nextChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    if (frames != 0 && (nextRate != rate || nextChannels != channels))
                        throw new IOException("Audio format changed mid-interval");
                    rate = nextRate;
                    channels = nextChannels;
                    if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) encoding = format.getInteger(MediaFormat.KEY_PCM_ENCODING);
                } else if (output >= 0) {
                    try {
                        ByteBuffer pcm = codec.getOutputBuffer(output);
                        if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            if (pcm == null || rate <= 0 || channels < 1 || channels > 32
                                    || (encoding != AudioFormat.ENCODING_PCM_16BIT
                                        && encoding != AudioFormat.ENCODING_PCM_FLOAT))
                                throw new IOException("Unsupported PCM format");
                            int bytes = encoding == AudioFormat.ENCODING_PCM_FLOAT ? 4 : 2;
                            pcm.limit(info.offset + info.size).position(info.offset);
                            pcm.order(ByteOrder.nativeOrder());
                            int count = info.size / (bytes * channels);
                            long frameCap = WINDOW_US * rate / 1_000_000L;
                            for (int frame = 0; frame < count && frames < frameCap; frame++) {
                                long at = info.presentationTimeUs + frame * 1_000_000L / rate;
                                int offset = info.offset + frame * bytes * channels;
                                if (at < startUs || at >= endUs) continue;
                                double a = sample(pcm, offset, encoding);
                                double b = channels < 2 ? 0 : sample(pcm, offset + bytes, encoding);
                                left += a * a;
                                right += b * b;
                                frames++;
                            }
                        }
                    } finally {
                        codec.releaseOutputBuffer(output, false);
                    }
                    outputDone = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                }
            }
            return new Result(rate, channels, frames, Math.sqrt(left / Math.max(1, frames)),
                    Math.sqrt(right / Math.max(1, frames)));
        } finally {
            try { if (codec != null) codec.release(); }
            finally { source.release(); }
        }
    }

    private static double sample(ByteBuffer data, int offset, int encoding) {
        if (encoding != AudioFormat.ENCODING_PCM_FLOAT) return data.getShort(offset) / 32768d;
        double v = data.getFloat(offset);
        return Double.isFinite(v) ? Math.max(-1, Math.min(1, v)) : 0;
    }
}
