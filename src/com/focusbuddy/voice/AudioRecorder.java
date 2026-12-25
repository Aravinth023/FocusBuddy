package com.focusbuddy.voice;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.function.Consumer;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineEvent;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.TargetDataLine;

/**
 * Captures microphone audio using {@code javax.sound.sampled} on a background thread
 * and encodes it as 16 kHz, 16-bit, mono PCM WAV bytes.
 */
public class AudioRecorder {

    public static final float SAMPLE_RATE = 16000.0f;
    public static final int SAMPLE_SIZE_BITS = 16;
    public static final int CHANNELS = 1;
    public static final boolean SIGNED = true;
    public static final boolean BIG_ENDIAN = false;

    private static final int BUFFER_SIZE_BYTES = 2048;

    private final AudioFormat format;
    private TargetDataLine targetLine;
    private Thread captureThread;
    private ByteArrayOutputStream pcmBuffer;
    private volatile boolean recording = false;
    private volatile long recordStartMillis = 0L;

    public AudioRecorder() {
        this.format = new AudioFormat(SAMPLE_RATE, SAMPLE_SIZE_BITS, CHANNELS, SIGNED, BIG_ENDIAN);
    }

    /**
     * Checks whether a compatible microphone input line is available on this system.
     */
    public boolean isMicrophoneAvailable() {
        DataLine.Info info = new DataLine.Info(TargetDataLine.class, format);
        return AudioSystem.isLineSupported(info);
    }

    /**
     * Starts asynchronous microphone capture on a daemon background thread.
     *
     * @param levelListener optional listener receiving normalized RMS levels in [0.0, 1.0]
     * @param errorListener optional listener invoked if an unexpected capture error occurs mid-stream
     * @throws VoiceException if microphone access is denied or no compatible input device is available
     */
    public synchronized void startRecording(Consumer<Double> levelListener, Consumer<String> errorListener)
            throws VoiceException {
        if (recording) {
            return;
        }

        DataLine.Info info = new DataLine.Info(TargetDataLine.class, format);
        if (!AudioSystem.isLineSupported(info)) {
            throw new VoiceException(
                    VoiceException.Category.MIC_UNAVAILABLE,
                    "No compatible microphone detected (16 kHz, 16-bit mono)."
            );
        }

        try {
            targetLine = (TargetDataLine) AudioSystem.getLine(info);
            targetLine.open(format);
            targetLine.start();
        } catch (SecurityException ex) {
            closeLineQuietly();
            throw new VoiceException(
                    VoiceException.Category.MIC_PERMISSION_DENIED,
                    "Microphone permission was denied by the system.",
                    ex
            );
        } catch (LineUnavailableException | IllegalArgumentException ex) {
            closeLineQuietly();
            throw new VoiceException(
                    VoiceException.Category.MIC_UNAVAILABLE,
                    "Microphone is unavailable or in use by another app.",
                    ex
            );
        }

        pcmBuffer = new ByteArrayOutputStream();
        recording = true;
        recordStartMillis = System.currentTimeMillis();

        captureThread = new Thread(() -> captureLoop(levelListener, errorListener), "FocusBuddy-MicCapture");
        captureThread.setDaemon(true);
        captureThread.start();
    }

    private void captureLoop(Consumer<Double> levelListener, Consumer<String> errorListener) {
        byte[] buffer = new byte[BUFFER_SIZE_BYTES];
        TargetDataLine line = this.targetLine;
        try {
            while (recording && line != null && line.isOpen()) {
                int bytesRead = line.read(buffer, 0, buffer.length);
                if (bytesRead > 0) {
                    synchronized (this) {
                        if (pcmBuffer != null) {
                            pcmBuffer.write(buffer, 0, bytesRead);
                        }
                    }
                    if (levelListener != null) {
                        levelListener.accept(calculateNormalizedRms(buffer, bytesRead));
                    }
                }
            }
        } catch (Exception ex) {
            if (recording && errorListener != null) {
                errorListener.accept("Microphone capture interrupted: " + ex.getMessage());
            }
        }
    }

    /**
     * Stops microphone capture and returns the recorded audio wrapped in a RIFF/WAVE header.
     */
    public byte[] stopRecording() {
        Thread threadToJoin;
        byte[] pcmBytes;

        synchronized (this) {
            if (!recording && targetLine == null) {
                return new byte[0];
            }
            recording = false;
            if (targetLine != null) {
                try {
                    targetLine.stop();
                } catch (Exception ignored) {}
                try {
                    targetLine.close();
                } catch (Exception ignored) {}
                targetLine = null;
            }
            threadToJoin = captureThread;
            captureThread = null;
        }

        if (threadToJoin != null && threadToJoin != Thread.currentThread()) {
            try {
                threadToJoin.join(500);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }

        synchronized (this) {
            pcmBytes = (pcmBuffer != null) ? pcmBuffer.toByteArray() : new byte[0];
            pcmBuffer = null;
        }

        if (pcmBytes.length == 0) {
            return new byte[0];
        }
        return wrapPcmAsWav(pcmBytes, format);
    }

    public boolean isRecording() {
        return recording;
    }

    public long getElapsedMillis() {
        if (!recording || recordStartMillis == 0L) {
            return 0L;
        }
        return Math.max(0L, System.currentTimeMillis() - recordStartMillis);
    }

    /**
     * Estimates duration in seconds for a WAV byte array generated by this recorder.
     */
    public static double estimateWavDurationSeconds(byte[] wavBytes) {
        if (wavBytes == null || wavBytes.length <= 44) {
            return 0.0;
        }
        int pcmBytes = wavBytes.length - 44;
        double bytesPerSecond = SAMPLE_RATE * CHANNELS * (SAMPLE_SIZE_BITS / 8.0);
        return pcmBytes / bytesPerSecond;
    }

    /**
     * Plays back WAV bytes asynchronously on a background thread (used for Mic Test and TTS playback).
     * Returns the {@link Clip} handle if opened so callers can stop playback early if needed.
     */
    public static Clip playWavAsync(byte[] wavBytes, Runnable onComplete, Consumer<String> onError) {
        if (wavBytes == null || wavBytes.length <= 44) {
            if (onError != null) {
                onError.accept("No audio recorded to play back.");
            }
            return null;
        }
        try {
            AudioInputStream ais = AudioSystem.getAudioInputStream(new ByteArrayInputStream(wavBytes));
            Clip clip = AudioSystem.getClip();
            clip.addLineListener(event -> {
                if (event.getType() == LineEvent.Type.STOP) {
                    clip.close();
                    try {
                        ais.close();
                    } catch (IOException ignored) {}
                    if (onComplete != null) {
                        onComplete.run();
                    }
                }
            });
            clip.open(ais);
            clip.start();
            return clip;
        } catch (Exception ex) {
            if (onError != null) {
                onError.accept("Could not play audio: " + ex.getMessage());
            }
            return null;
        }
    }

    private void closeLineQuietly() {
        if (targetLine != null) {
            try {
                targetLine.stop();
            } catch (Exception ignored) {}
            try {
                targetLine.close();
            } catch (Exception ignored) {}
            targetLine = null;
        }
    }

    private static double calculateNormalizedRms(byte[] buffer, int bytesRead) {
        int samples = bytesRead / 2;
        if (samples == 0) {
            return 0.0;
        }
        double sumSquares = 0.0;
        for (int i = 0; i + 1 < bytesRead; i += 2) {
            int low = buffer[i] & 0xFF;
            int high = buffer[i + 1];
            short sample = (short) ((high << 8) | low);
            double norm = sample / 32768.0;
            sumSquares += norm * norm;
        }
        double rms = Math.sqrt(sumSquares / samples);
        // Amplify slightly for readable UI meter response on normal speech levels
        return Math.min(1.0, rms * 3.5);
    }

    private static byte[] wrapPcmAsWav(byte[] pcmData, AudioFormat format) {
        int totalDataLen = pcmData.length + 36;
        long sampleRate = (long) format.getSampleRate();
        int channels = format.getChannels();
        int bitsPerSample = format.getSampleSizeInBits();
        long byteRate = sampleRate * channels * bitsPerSample / 8;
        int blockAlign = channels * bitsPerSample / 8;

        ByteArrayOutputStream out = new ByteArrayOutputStream(44 + pcmData.length);
        try {
            out.write(new byte[]{'R', 'I', 'F', 'F'});
            writeIntLE(out, totalDataLen);
            out.write(new byte[]{'W', 'A', 'V', 'E'});
            out.write(new byte[]{'f', 'm', 't', ' '});
            writeIntLE(out, 16); // Subchunk1Size for PCM
            writeShortLE(out, (short) 1); // AudioFormat = 1 (PCM)
            writeShortLE(out, (short) channels);
            writeIntLE(out, (int) sampleRate);
            writeIntLE(out, (int) byteRate);
            writeShortLE(out, (short) blockAlign);
            writeShortLE(out, (short) bitsPerSample);
            out.write(new byte[]{'d', 'a', 't', 'a'});
            writeIntLE(out, pcmData.length);
            out.write(pcmData);
        } catch (IOException ignored) {
            // ByteArrayOutputStream does not throw IOException
        }
        return out.toByteArray();
    }

    private static void writeIntLE(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write((value >> 8) & 0xFF);
        out.write((value >> 16) & 0xFF);
        out.write((value >> 24) & 0xFF);
    }

    private static void writeShortLE(ByteArrayOutputStream out, short value) {
        out.write(value & 0xFF);
        out.write((value >> 8) & 0xFF);
    }
}
