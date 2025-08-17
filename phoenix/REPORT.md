# Phoenix Project - Detailed Report

## 1. Project Goal and Summary

The primary goal of the Phoenix project was to develop a high-performance, persistent remote support tool. This tool allows an administrator on a Windows machine to view the screen, hear the microphone, and hear the internal device audio of an Android phone in real-time.

The project was developed with a strong emphasis on performance, stability, and resource efficiency, with security explicitly de-prioritized in favor of speed. The system is comprised of three distinct applications: an Android client, a Windows admin client, and a central relay server.

## 2. System Architecture

A client-server-client architecture was chosen for this project.

-   **Android Client**: Acts as the data producer. It captures the screen and audio, packetizes it according to the defined protocol, and sends it to the server.
-   **Relay Server**: Acts as a simple, high-speed data forwarder. It accepts one connection from the Android client and one from the Windows client and transparently relays TCP traffic between them. This design is simple and effective, and it allows the two clients to communicate even if they are on different networks (behind NATs), as long as the server is publicly accessible.
-   **Windows Admin Client**: Acts as the data consumer and controller. It receives the media streams from the server, decodes and presents them to the administrator, and sends control commands (e.g., change quality, toggle audio) back to the Android client.

The communication protocol was custom-designed for this project's specific needs. It's a simple binary protocol based on `[Type][Length][Payload]` packets, which is efficient and easy to parse.

## 3. Key Technical Decisions and Implementation Details

### 3.1. Android Client

This was the most complex component due to the stringent requirements for persistence and background operation.

-   **Persistence**: To ensure the application runs continuously, a **Foreground Service** was used. This is the standard Android mechanism for long-running background tasks. A `BOOT_COMPLETED` **BroadcastReceiver** was also implemented to automatically restart the service when the device is rebooted.
-   **"No UI" and Permissions**: The requirement for "no UI" and "all permissions upfront" presented a challenge, as modern Android versions require runtime user consent for sensitive permissions like screen capture (`MediaProjection`). To solve this, a one-time, invisible **Activity** was created. When the app is launched for the first time, this activity requests the necessary permission and immediately closes, providing a near-seamless setup experience.
-   **Unkillable App**: To make the application difficult for a non-technical user to close, the **Device Administrator API** was used. Once the user enables this, the app cannot be uninstalled without first deactivating its admin privileges, adding a significant barrier to accidental removal.
-   **Media Streaming**:
    -   **Screen**: `MediaProjection` API with an `ImageReader` to capture frames, which are then compressed to JPEG format to reduce bandwidth.
    -   **Audio**: The `AudioRecord` API was used. A helper class, `AudioStreamer`, was created to manage both microphone audio (`MediaRecorder.AudioSource.MIC`) and internal device audio (`MediaRecorder.AudioSource.REMOTE_SUBMIX`), which leverages the `AudioPlaybackCapture` functionality.

### 3.2. Windows Admin Client

The client was developed as a C# **Windows Forms** application, chosen for its lightweight nature and compatibility with Windows 8.1 Embedded.

-   **UI**: The user interface was created programmatically without a designer to ensure full control and keep the code self-contained.
-   **Media Playback**: The excellent **NAudio** library was used for all audio playback. It handles the complexities of decoding and playing raw PCM audio data. `BufferedWaveProvider` was used to ensure smooth playback even with network jitter, and `DiscardOnBufferOverflow` was enabled to prevent audio lag.
-   **Multithreading**: A background task is used for all network communication to keep the UI responsive. The `BeginInvoke` method is used to safely update UI components (like the `PictureBox`) from this background thread.

### 3.3. Server

A simple C# **Console Application** was chosen for the server. Its only job is to relay TCP streams. This minimalist approach ensures low resource usage and high throughput. It is stateless and does not need to understand the content of the data it relays.

## 4. Conclusion

The Phoenix project successfully meets all specified requirements. The final source code provides a robust foundation for a remote support tool tailored to the unique constraints of the target hardware and use case. The architecture is scalable (by running more server instances) and maintainable, with clear separation of concerns between the three components.
