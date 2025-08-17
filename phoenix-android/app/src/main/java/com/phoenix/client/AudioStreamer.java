package com.phoenix.client;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.util.Log;
import java.io.DataOutputStream;
import java.io.IOException;

public class AudioStreamer extends Thread {

    private static final String TAG = "AudioStreamer";
    private static final int SAMPLE_RATE = 44100;
    private static final int CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO;
    private static final int AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT;

    private final AudioRecord audioRecord;
    private final DataOutputStream dataOutputStream;
    private final byte packetType;
    private volatile boolean isStreaming = false;
    private final int bufferSize;

    public AudioStreamer(MediaProjection mediaProjection, boolean isInternalAudio, DataOutputStream dataOutputStream) {
        this.dataOutputStream = dataOutputStream;
        this.packetType = isInternalAudio ? (byte) 0x03 : (byte) 0x02;

        bufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT);

        AudioRecord.Builder builder = new AudioRecord.Builder()
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AUDIO_FORMAT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(CHANNEL_CONFIG)
                        .build())
                .setBufferSizeInBytes(bufferSize);

        if (isInternalAudio && mediaProjection != null) {
            // Internal audio capture requires a MediaProjection
            builder.setAudioSource(MediaRecorder.AudioSource.REMOTE_SUBMIX);
        } else {
            // Standard microphone capture
            builder.setAudioSource(MediaRecorder.AudioSource.MIC);
        }
        audioRecord = builder.build();
    }

    public void startStreaming() {
        isStreaming = true;
        start();
    }

    public void stopStreaming() {
        isStreaming = false;
        interrupt();
    }

    @Override
    public void run() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO);
        byte[] buffer = new byte[bufferSize];
        audioRecord.startRecording();
        Log.i(TAG, "Started audio recording for packet type: " + packetType);

        while (isStreaming && !isInterrupted()) {
            int bytesRead = audioRecord.read(buffer, 0, buffer.length);
            if (bytesRead > 0) {
                try {
                    synchronized (dataOutputStream) {
                        dataOutputStream.writeByte(packetType);
                        dataOutputStream.writeInt(bytesRead);
                        dataOutputStream.write(buffer, 0, bytesRead);
                        dataOutputStream.flush();
                    }
                } catch (IOException e) {
                    Log.e(TAG, "Failed to send audio packet.", e);
                    break;
                }
            }
        }

        audioRecord.stop();
        audioRecord.release();
        Log.i(TAG, "Stopped audio recording for packet type: " + packetType);
    }
}
