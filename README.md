# Instaroll: Connectionless BLE High-Density Network

Instaroll is a Mobile native application and custom native Android protocol designed for **offline, high-density, hyper-local data transmission**. 

Instead of relying on Wi-Fi, cellular data, or slow Bluetooth pairing (GATT connections), Instaroll uses raw Bluetooth Low Energy (BLE) Extended Advertising packets to instantly transmit tiny data payloads across devices.

## The Strategy: Connectionless BLE

Traditional Bluetooth requires users to discover a device, select it, negotiate a connection, and pair. This takes 5-10 seconds and usually caps at 7 concurrent connections. 

**Instaroll bypasses connections entirely.** It operates strictly on the BLE Advertising channels. Nodes broadcast custom bytes disguised as Manufacturer Data (`0xFFFF`), and a Hub node continuously scans the airwaves to scoop up these packets in milliseconds.

### Key Advantages
* **Zero Friction Onboarding:** No QR codes, no pairing prompts, no Wi-Fi passwords. The app just works the second it's opened.
* **Massive Concurrency:** A single Hub node can "hear" and log dozens of nodes per second.
* **Offline First:** Operates entirely on the 2.4GHz radio spectrum. No internet required.
* **Tiny Payloads:** Perfect for sending IDs, states, or ACKs (e.g., `[ID: 42, State: 01]`).

### Ideal Use Cases
1. **Roll Call / Emergencies:** Instantly verify 100+ people at an offline rally point.
2. **Live Audience Polling:** Collect votes in a dense conference hall where Wi-Fi is jammed.
3. **Questionnaire:** Digital questionnaire without internet

---

## Tech Stack
* **Frontend:** React Native, Expo
* **Native Modules:** Kotlin (Android) and Swift (iOS)
* **Hardware API:** Android `BluetoothLeScanner` and `BluetoothLeAdvertiser`
* **Testing:** Linux BlueZ, `btmon`, and nRF Connect

---

## How the App Works

The app features a unified interface where a device can act as either a **Hub** or a **Node**.

* **Hub Mode (Listener):** Activates the Android BLE Scanner. It filters the airwaves specifically for the `0xFFFF` Manufacturer ID. When a packet is caught, the Hub parses the payload and dynamically lights up the corresponding node on a 100-node UI grid.
* **Node Mode (Broadcaster):** Activates the Android BLE Advertiser. It continuously shouts a customized BLE extended advertisement into the room containing the device's assigned ID.

---
