# Phoenix Communication Protocol

This document defines the simple TCP-based communication protocol used by the Phoenix remote support application. The protocol is designed for performance and low overhead, with no encryption.

## Packet Structure

All communication between the clients and the server is done through packets. Each packet has the following structure:

| Field          | Size (bytes)   | Description                                           |
|----------------|----------------|-------------------------------------------------------|
| **Packet Type**| 1              | A single byte identifying the type of data in the payload. |
| **Payload Length**| 4            | A 32-bit integer (big-endian) specifying the size of the payload. |
| **Payload**    | Variable       | The actual data being transmitted.                      |

---

## Packet Types

### Data Packets (Android Client -> Server -> Admin Client)

These packets are used to stream data from the phone to the admin.

- **`0x01` - Screen Frame:**
  - **Payload:** A compressed image frame (e.g., JPEG).
- **`0x02` - Microphone Audio Chunk:**
  - **Payload:** A chunk of raw audio data (e.g., PCM) from the microphone.
- **`0x03` - Internal Audio Chunk:**
  - **Payload:** A chunk of raw audio data (e.g., PCM) from the device's internal audio output.

### Control Packets (Admin Client -> Server -> Android Client)

These packets are used to send commands from the admin to the phone.

- **`0x10` - Control Command:**
  - The payload for this packet type has its own structure, defined below.

---

## Control Command Payload Structure

When the **Packet Type** is `0x10`, the payload is structured as follows:

| Field          | Size (bytes) | Description                               |
|----------------|----------------|-------------------------------------------|
| **Command ID** | 1              | A single byte identifying the command.    |
| **Command Value**| 1            | A single byte representing the value for the command. |

### Command IDs and Values

- **Command ID `0x01` - Set Screen Quality:**
  - **Values:**
    - `0x00`: Low (2 seconds per frame)
    - `0x01`: Medium (2 frames per second)
    - `0x02`: High (real-time streaming)

- **Command ID `0x02` - Toggle Microphone Audio:**
  - **Values:**
    - `0x00`: Off
    - `0x01`: On

- **Command ID `0x03` - Toggle Internal Audio:**
  - **Values:**
    - `0x00`: Off
    - `0x01`: On
