import React, { useState, useEffect, useRef } from 'react';
import { View, Text, TouchableOpacity, ScrollView, StyleSheet, Alert, AppState } from 'react-native';
import BleModule from '../../modules/ble-module';
import { EventSubscription } from 'expo-modules-core';
import { sha256 } from 'react-native-sha256';

export default function HomeScreen() {
  const [logs, setLogs] = useState<string[]>([]);
  const [isScanning, setIsScanning] = useState(false);
  const [isAdvertising, setIsAdvertising] = useState(false);
  const [subscription, setSubscription] = useState<EventSubscription | null>(null);
  const [isSupported, setIsSupported] = useState<boolean | null>(null);
  const [permissionsGranted, setPermissionsGranted] = useState<boolean | null>(null);
  const [bluetoothEnabled, setBluetoothEnabled] = useState<boolean | null>(null);
  const scrollViewRef = useRef<ScrollView>(null);

  useEffect(() => {
    const initBle = async () => {
      try {
        const isGranted = await BleModule.requestPermissions();
        setPermissionsGranted(isGranted);
        
        if (!isGranted) {
          addLog('Error: Bluetooth permissions denied.');
          return; // Stop initialization loop
        }
        
        addLog('BLE Permissions granted.');
        
        const isEnabled = await BleModule.isBluetoothEnabled();
        setBluetoothEnabled(isEnabled);
        
        // Check for extended advertising support
        const supported = await BleModule.isExtendedAdvertisingSupported();
        setIsSupported(supported);
        if (!supported) {
          addLog('Error: Extended Advertising is NOT supported on this device.');
        } else {
          addLog('Extended Advertising is supported.');
        }
      } catch (e: any) {
        addLog(`Init error: ${e.message}`);
        Alert.alert('Init Error', e.message);
      }
    };
    initBle();

    const subscription = AppState.addEventListener('change', nextAppState => {
      if (nextAppState === 'active') {
        // Re-check bluetooth when coming to foreground
         BleModule.isBluetoothEnabled().then((enabled: boolean) => {
           setBluetoothEnabled(enabled);
           if (enabled && isSupported === null && permissionsGranted) {
             initBle(); // Continue initialization if it was stuck
           }
         }).catch(console.error);
      }
    });

    const logSub = BleModule.addListener('onLog', (event) => {
      addLog(`[Native] ${event.message}`);
    });

    const errorSub = BleModule.addListener('onBleError', (event) => {
      addLog(`[BLE Error] ${event.code}: ${event.message}`);
      Alert.alert('BLE Error', `${event.code}\n${event.message}`);
    });

    return () => {
      // Cleanup on unmount
      if (isScanning) BleModule.stopHubFlow();
      if (isAdvertising) BleModule.stopNodeFlow();
      if (subscription) subscription.remove();
      errorSub.remove();
      logSub.remove();
      subscription.remove();
    };
  }, []);

  const addLog = (message: string) => {
    setLogs((prev) => [...prev, `[${new Date().toLocaleTimeString()}] ${message}`]);
  };

  const ensureBluetoothEnabled = async (): Promise<boolean> => {
     try {
       let isEnabled = await BleModule.isBluetoothEnabled();
       if (!isEnabled) {
         addLog('Bluetooth is disabled. Requesting user to enable...');
         isEnabled = await BleModule.requestEnableBluetooth();
         if (!isEnabled) {
            Alert.alert('Bluetooth Required', 'Please enable Bluetooth to use this feature.');
            addLog('User declined to enable Bluetooth.');
            return false;
         }
       }
       setBluetoothEnabled(true);
       
       if (isSupported === null) {
          const supported = await BleModule.isExtendedAdvertisingSupported();
          setIsSupported(supported);
       }
       return true;
     } catch(e) {
       console.error(e);
       return false;
      }
   };

  const MOCK_SLAVE_COUNT = 5;
  const MOCK_SESSION_ID = "123e4567-e89b-12d3-a456-426614174000";
  const MOCK_EMAIL = "test2@example.com";
  const MOCK_BITMAP_IDX = 1;

  const toggleHub = async () => {
    if (isScanning) {
      try {
        await BleModule.stopHubFlow();
        if (subscription) {
          subscription.remove();
          setSubscription(null);
        }
        setIsScanning(false);
        addLog('Stopped hub flow.');
      } catch (e: any) {
        addLog(`Error stopping hub: ${e.message}`);
        Alert.alert('Hub Stop Error', e.message);
      }
    } else {
      const isBleReady = await ensureBluetoothEnabled();
      if (!isBleReady) return;

      try {
        addLog('Starting Hub Flow...');
        await BleModule.startHubFlow(MOCK_SESSION_ID, Date.now(), Date.now() + 60000, MOCK_SLAVE_COUNT);
        setIsScanning(true);
        addLog('Started hub flow successfully.');
        
        const sub = BleModule.addListener('onNodeFound', (event) => {
          addLog(`Node Found: Index ${event.index} / Hash ${event.nodeId.substring(0, 8)}...`);
        });
        setSubscription(sub);
      } catch (e: any) {
        addLog(`Error starting hub: ${e.message}`);
        Alert.alert('Hub Start Error', e.message);
      }
    }
  };

  const toggleNode = async () => {
    if (isAdvertising) {
      try {
        await BleModule.stopNodeFlow();
        if (subscription) {
          subscription.remove();
          setSubscription(null);
        }
        setIsAdvertising(false);
        addLog('Stopped node flow.');
      } catch (e: any) {
        addLog(`Error stopping node: ${e.message}`);
        Alert.alert('Node Stop Error', e.message);
      }
    } else {
      const isBleReady = await ensureBluetoothEnabled();
      if (!isBleReady) return;

      try {
        const tokenHash = await sha256(MOCK_SESSION_ID + MOCK_EMAIL);
        addLog(`Starting Node Flow (Index ${MOCK_BITMAP_IDX}, Hash ${tokenHash.substring(0, 8)})`);
        
        const sub = BleModule.addListener('onNodeAcked', (event) => {
          addLog(`Node Acked! Hub recognized index ${event.index}.`);
          setIsAdvertising(false);
          sub.remove();
          setSubscription(null);
        });
        setSubscription(sub);

        await BleModule.startNodeFlow(MOCK_SESSION_ID, tokenHash, MOCK_BITMAP_IDX);
        setIsAdvertising(true);
        addLog('Started node flow successfully.');
      } catch (e: any) {
        addLog(`Error starting node: ${e.message}`);
        Alert.alert('Node Start Error', e.message);
      }
    }
  };

  if (isSupported === false) {
    return (
      <View style={styles.unsupportedContainer}>
        <Text style={styles.unsupportedTitle}>Unsupported Device</Text>
        <Text style={styles.unsupportedText}>
          Your device does not support Bluetooth LE Extended Advertising.
        </Text>
        <Text style={styles.unsupportedText}>
          This app requires this feature to broadcast large packets reliably.
        </Text>
      </View>
    );
  }

  if (permissionsGranted === false) {
    return (
      <View style={styles.unsupportedContainer}>
        <Text style={styles.unsupportedTitle}>Permissions Denied</Text>
        <Text style={styles.unsupportedText}>
          The app requires Bluetooth and Location permissions to function.
        </Text>
        <Text style={styles.unsupportedText}>
          Please enable them in your device settings and restart the app.
        </Text>
      </View>
    );
  }


  return (
    <View style={styles.container}>
      <View style={styles.buttonContainer}>
        <TouchableOpacity
          style={[styles.button, isScanning ? styles.buttonDanger : styles.buttonPrimary]}
          onPress={toggleHub}
        >
          <Text style={styles.buttonText}>
            {isScanning ? "Stop Hub (Scan)" : "Start Hub (Scan)"}
          </Text>
        </TouchableOpacity>
        <View style={styles.spacer} />
        <TouchableOpacity
          style={[styles.button, isAdvertising ? styles.buttonDanger : styles.buttonPrimary]}
          onPress={toggleNode}
        >
          <Text style={styles.buttonText}>
            {isAdvertising ? "Stop Node (Broadcast)" : "Start Node (Broadcast)"}
          </Text>
        </TouchableOpacity>
      </View>

      <Text style={styles.logTitle}>Event Logs:</Text>
      <ScrollView 
        style={styles.logContainer} 
        contentContainerStyle={styles.logContent}
        ref={scrollViewRef}
        onContentSizeChange={() => scrollViewRef.current?.scrollToEnd({ animated: true })}
      >
        {logs.map((log, index) => (
          <Text key={index} style={styles.logText}>
            {log}
          </Text>
        ))}
      </ScrollView>
    </View>
  );
}

const styles = StyleSheet.create({
  container: {
    flex: 1,
    padding: 16,
    backgroundColor: '#fff',
  },
  buttonContainer: {
    marginBottom: 20,
  },
  button: {
    paddingVertical: 12,
    paddingHorizontal: 16,
    borderRadius: 8,
    alignItems: 'center',
  },
  buttonPrimary: {
    backgroundColor: '#007AFF',
  },
  buttonDanger: {
    backgroundColor: 'red',
  },
  buttonText: {
    color: '#fff',
    fontSize: 16,
    fontWeight: '600',
  },
  spacer: {
    height: 10,
  },
  logTitle: {
    fontSize: 18,
    fontWeight: 'bold',
    marginBottom: 10,
  },
  logContainer: {
    flex: 1,
    backgroundColor: '#f0f0f0',
    borderRadius: 8,
    padding: 10,
  },
  logContent: {
    flexGrow: 1,
    paddingBottom: 20,
  },
  logText: {
    fontFamily: 'monospace',
    fontSize: 12,
    marginBottom: 4,
    color: '#333',
  },
  unsupportedContainer: {
    flex: 1,
    justifyContent: 'center',
    alignItems: 'center',
    padding: 24,
    backgroundColor: '#fff',
  },
  unsupportedTitle: {
    fontSize: 22,
    fontWeight: 'bold',
    color: '#D32F2F',
    marginBottom: 16,
  },
  unsupportedText: {
    fontSize: 16,
    textAlign: 'center',
    color: '#555',
    marginBottom: 8,
  },
});
