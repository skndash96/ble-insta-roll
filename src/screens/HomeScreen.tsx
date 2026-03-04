import React, { useState, useEffect, useRef } from 'react';
import { View, Text, TouchableOpacity, ScrollView, StyleSheet, Alert } from 'react-native';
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

    const logSub = BleModule.addListener('onLog', (event) => {
      addLog(`[Native] ${event.message}`);
    });

    const errorSub = BleModule.addListener('onBleError', (event) => {
      addLog(`[BLE Error] ${event.code}: ${event.message}`);
      Alert.alert('BLE Error', `${event.code}\n${event.message}`);
    });

    return () => {
      // Cleanup on unmount
      if (isScanning) BleModule.stopMasterFlow();
      if (isAdvertising) BleModule.stopSlaveFlow();
      if (subscription) subscription.remove();
      errorSub.remove();
      logSub.remove();
    };
  }, []);

  const addLog = (message: string) => {
    setLogs((prev) => [...prev, `[${new Date().toLocaleTimeString()}] ${message}`]);
  };

  const MOCK_SLAVE_COUNT = 5;
  const MOCK_SESSION_ID = "123e4567-e89b-12d3-a456-426614174000";
  const MOCK_EMAIL = "test1@example.com"
  const MOCK_BITMAP_IDX = 0

  const toggleMaster = async () => {
    if (isScanning) {
      try {
        await BleModule.stopMasterFlow();
        if (subscription) {
          subscription.remove();
          setSubscription(null);
        }
        setIsScanning(false);
        addLog('Stopped master flow.');
      } catch (e: any) {
        addLog(`Error stopping master: ${e.message}`);
        Alert.alert('Master Stop Error', e.message);
      }
    } else {
      try {
        addLog('Starting Master Flow...');
        await BleModule.startMasterFlow(MOCK_SESSION_ID, Date.now(), Date.now() + 60000, MOCK_SLAVE_COUNT);
        setIsScanning(true);
        addLog('Started master flow successfully.');
        
        const sub = BleModule.addListener('onSlaveFound', (event) => {
          addLog(`Slave Found: Index ${event.index} / Hash ${event.slaveId.substring(0, 8)}...`);
        });
        setSubscription(sub);
      } catch (e: any) {
        addLog(`Error starting master: ${e.message}`);
        Alert.alert('Master Start Error', e.message);
      }
    }
  };

  const toggleSlave = async () => {
    if (isAdvertising) {
      try {
        await BleModule.stopSlaveFlow();
        if (subscription) {
          subscription.remove();
          setSubscription(null);
        }
        setIsAdvertising(false);
        addLog('Stopped slave flow.');
      } catch (e: any) {
        addLog(`Error stopping slave: ${e.message}`);
        Alert.alert('Slave Stop Error', e.message);
      }
    } else {
      try {
        const tokenHash = await sha256(MOCK_SESSION_ID + MOCK_EMAIL);
        addLog(`Starting Slave Flow (Index ${MOCK_BITMAP_IDX}, Hash ${tokenHash.substring(0, 8)})`);
        
        const sub = BleModule.addListener('onSlaveAcked', (event) => {
          addLog(`Slave Acked! Master recognized index ${event.index}.`);
          setIsAdvertising(false);
          sub.remove();
          setSubscription(null);
        });
        setSubscription(sub);

        await BleModule.startSlaveFlow(MOCK_SESSION_ID, tokenHash, MOCK_BITMAP_IDX);
        setIsAdvertising(true);
        addLog('Started slave flow successfully.');
      } catch (e: any) {
        addLog(`Error starting slave: ${e.message}`);
        Alert.alert('Slave Start Error', e.message);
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
          onPress={toggleMaster}
        >
          <Text style={styles.buttonText}>
            {isScanning ? "Stop Master (Scan)" : "Start Master (Scan)"}
          </Text>
        </TouchableOpacity>
        <View style={styles.spacer} />
        <TouchableOpacity
          style={[styles.button, isAdvertising ? styles.buttonDanger : styles.buttonPrimary]}
          onPress={toggleSlave}
        >
          <Text style={styles.buttonText}>
            {isAdvertising ? "Stop Slave (Broadcast)" : "Start Slave (Broadcast)"}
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
