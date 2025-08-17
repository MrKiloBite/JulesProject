package com.phoenix.client;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.IBinder;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.WindowManager;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PhoenixService extends Service {

    private static final String TAG = "PhoenixService";
    private static final String NOTIFICATION_CHANNEL_ID = "PhoenixServiceChannel";
    private static final int NOTIFICATION_ID = 1;

    private static final String SERVER_HOST = "192.168.1.100";
    private static final int SERVER_PORT = 19988;

    private final ExecutorService executorService = Executors.newCachedThreadPool();
    private volatile boolean isRunning = false;

    private MediaProjectionManager mediaProjectionManager;
    private MediaProjection mediaProjection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;

    private AudioStreamer micAudioStreamer;
    private AudioStreamer internalAudioStreamer;

    private int screenDensity;
    private int displayWidth;
    private int displayHeight;

    // --- Control Flags ---
    private volatile int frameIntervalMs = 500; // Default: Medium (2fps)
    private volatile boolean micEnabled = true;
    private volatile boolean internalAudioEnabled = true;

    @Override
    public void onCreate() {
        super.onCreate();
        mediaProjectionManager = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        WindowManager windowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        DisplayMetrics metrics = new DisplayMetrics();
        windowManager.getDefaultDisplay().getMetrics(metrics);
        screenDensity = metrics.densityDpi;
        displayWidth = metrics.widthPixels;
        displayHeight = metrics.heightPixels;

        createNotificationChannel();
        Notification notification = new Notification.Builder(this, NOTIFICATION_CHANNEL_ID)
                .setContentTitle("Phoenix Service")
                .setContentText("Remote support service is running.")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .build();
        startForeground(NOTIFICATION_ID, notification);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.d(TAG, "Service starting...");
        if (intent != null && intent.getAction() == null) {
            int resultCode = intent.getIntExtra("resultCode", Activity.RESULT_CANCELED);
            Intent data = intent.getParcelableExtra("data");
            if (data != null) {
                mediaProjection = mediaProjectionManager.getMediaProjection(resultCode, data);
            }
        }

        if (!isRunning) {
            isRunning = true;
            executorService.submit(this::runConnectionLoop);
        }

        return START_STICKY;
    }

    private void runConnectionLoop() {
        while (isRunning) {
            try (Socket socket = new Socket(SERVER_HOST, SERVER_PORT);
                 DataOutputStream dataOutputStream = new DataOutputStream(socket.getOutputStream());
                 DataInputStream dataInputStream = new DataInputStream(socket.getInputStream())) {

                Log.i(TAG, "Connected to server.");

                // Start all streaming threads
                startAllStreams(dataOutputStream);

                // Start listening for commands from the admin client
                listenForCommands(dataInputStream, dataOutputStream);

            } catch (IOException e) {
                Log.e(TAG, "Connection failed or lost: " + e.getMessage());
            } finally {
                stopAllStreams();
                try {
                    Thread.sleep(5000); // Wait before reconnecting
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }

    private void startAllStreams(DataOutputStream dataOutputStream) {
        // Start Screen Capture
        startScreenCapture(dataOutputStream);

        // Start Audio Streams
        if (micEnabled) {
            micAudioStreamer = new AudioStreamer(mediaProjection, false, dataOutputStream);
            micAudioStreamer.startStreaming();
        }
        if (internalAudioEnabled) {
            internalAudioStreamer = new AudioStreamer(mediaProjection, true, dataOutputStream);
            internalAudioStreamer.startStreaming();
        }
    }

    private void stopAllStreams() {
        stopScreenCapture();
        if (micAudioStreamer != null) micAudioStreamer.stopStreaming();
        if (internalAudioStreamer != null) internalAudioStreamer.stopStreaming();
        Log.i(TAG, "All streams stopped.");
    }

    private void listenForCommands(DataInputStream inputStream, DataOutputStream outputStream) throws IOException {
        while(isRunning) {
            byte packetType = inputStream.readByte();
            if (packetType == 0x10) { // Control Packet
                // The server just relays, so the payload is the actual command packet
                // from the admin client. We need to read the full packet as defined.
                int payloadLength = inputStream.readInt();
                byte[] payload = new byte[payloadLength];
                inputStream.readFully(payload);

                if(payload.length == 2) {
                    byte commandId = payload[0];
                    byte commandValue = payload[1];
                    handleCommand(commandId, commandValue, outputStream);
                }
            }
        }
    }

    private void handleCommand(byte commandId, byte commandValue, DataOutputStream dataOutputStream) {
        Log.d(TAG, "Received command: " + commandId + " with value: " + commandValue);
        switch (commandId) {
            case 0x01: // Set Screen Quality
                if (commandValue == 0x00) frameIntervalMs = 2000; // Low
                else if (commandValue == 0x01) frameIntervalMs = 500; // Medium
                else frameIntervalMs = 33; // High (approx 30fps)
                break;
            case 0x02: // Toggle Mic
                micEnabled = (commandValue == 0x01);
                if (micEnabled && micAudioStreamer == null) {
                    micAudioStreamer = new AudioStreamer(mediaProjection, false, dataOutputStream);
                    micAudioStreamer.startStreaming();
                } else if (!micEnabled && micAudioStreamer != null) {
                    micAudioStreamer.stopStreaming();
                    micAudioStreamer = null;
                }
                break;
            case 0x03: // Toggle Internal Audio
                internalAudioEnabled = (commandValue == 0x01);
                if (internalAudioEnabled && internalAudioStreamer == null) {
                    internalAudioStreamer = new AudioStreamer(mediaProjection, true, dataOutputStream);
                    internalAudioStreamer.startStreaming();
                } else if (!internalAudioEnabled && internalAudioStreamer != null) {
                    internalAudioStreamer.stopStreaming();
                    internalAudioStreamer = null;
                }
                break;
        }
    }

    private void startScreenCapture(DataOutputStream dataOutputStream) {
        if (mediaProjection == null) {
            Log.e(TAG, "MediaProjection is not available.");
            return;
        }
        executorService.submit(() -> {
            imageReader = ImageReader.newInstance(displayWidth, displayHeight, PixelFormat.RGBA_8888, 2);
            virtualDisplay = mediaProjection.createVirtualDisplay(TAG, displayWidth, displayHeight, screenDensity,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, imageReader.getSurface(), null, null);

            while (isRunning && virtualDisplay != null) {
                try (Image image = imageReader.acquireLatestImage()) {
                    if (image != null) {
                        // ... (image processing and sending logic as before)
                        Image.Plane[] planes = image.getPlanes();
                        ByteBuffer buffer = planes[0].getBuffer();
                        int pixelStride = planes[0].getPixelStride();
                        int rowStride = planes[0].getRowStride();
                        int rowPadding = rowStride - pixelStride * displayWidth;

                        Bitmap bitmap = Bitmap.createBitmap(displayWidth + rowPadding / pixelStride, displayHeight, Bitmap.Config.ARGB_8888);
                        bitmap.copyPixelsFromBuffer(buffer);

                        ByteArrayOutputStream jpegStream = new ByteArrayOutputStream();
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 70, jpegStream);
                        byte[] jpegData = jpegStream.toByteArray();

                        synchronized (dataOutputStream) {
                            dataOutputStream.writeByte(0x01);
                            dataOutputStream.writeInt(jpegData.length);
                            dataOutputStream.write(jpegData);
                            dataOutputStream.flush();
                        }
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Screen capture error", e);
                    break;
                }
                try {
                    Thread.sleep(frameIntervalMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        });
    }

    private void stopScreenCapture() {
        if (virtualDisplay != null) {
            virtualDisplay.release();
            virtualDisplay = null;
        }
        if (imageReader != null) {
            imageReader.close();
            imageReader = null;
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    NOTIFICATION_CHANNEL_ID, "Phoenix Service Channel", NotificationManager.IMPORTANCE_DEFAULT);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onDestroy() {
        super.onDestroy();
        isRunning = false;
        executorService.shutdownNow();
        stopAllStreams();
        if (mediaProjection != null) {
            mediaProjection.stop();
        }
        Log.d(TAG, "Service destroyed.");
    }
}
