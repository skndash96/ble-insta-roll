import React, { useState, useEffect, useRef } from 'react';
import { View, Text, TouchableOpacity, ScrollView, StyleSheet, Alert } from 'react-native';
import BleModule from '../../modules/ble-module';
import { useNavigation } from '@react-navigation/native';
import { EventSubscription } from 'expo-modules-core';

export default function HomeScreen() {
  const [logs, setLogs] = useState<string[]>([]);
  const [isScanning, setIsScanning] = useState(false);
  const [isAdvertising, setIsAdvertising] = useState(false);
  const [subscription, setSubscription] = useState<EventSubscription | null>(null);
  const scrollViewRef = useRef<ScrollView>(null);

  useEffect(() => {
    const initBle = async () => {
      try {
        await BleModule.requestPermissions();
        addLog('BLE Permissions requested.');
      } catch (e: any) {
        addLog(`Permission error: ${e.message}`);
        Alert.alert('Permission Error', e.message);
      }
    };
    initBle();

    const errorSub = BleModule.addListener('onBleError', (event) => {
      addLog(`[BLE Error] ${event.code}: ${event.message}`);
      Alert.alert('BLE Error', `${event.code}\n${event.message}`);
    });

    return () => {
      // Cleanup on unmount
      if (isScanning) BleModule.stopScanning();
      if (isAdvertising) BleModule.stopAdvertising();
      if (subscription) subscription.remove();
      errorSub.remove();
    };
  }, []);

  const addLog = (message: string) => {
    setLogs((prev) => [...prev, `[${new Date().toLocaleTimeString()}] ${message}`]);
  };

  const toggleMaster = async () => {
    if (isScanning) {
      try {
        await BleModule.stopScanning();
        if (subscription) {
          subscription.remove();
          setSubscription(null);
        }
        setIsScanning(false);
        addLog('Stopped scanning.');
      } catch (e: any) {
        addLog(`Error stopping scan: ${e.message}`);
        Alert.alert('Scan Stop Error', e.message);
      }
    } else {
      try {
        addLog('Starting Master (Scan)...');
        await BleModule.startScanning();
        setIsScanning(true);
        addLog('Started scanning successfully.');
        
        const sub = BleModule.addListener('onPacketReceived', (event) => {
          addLog(`Packet received: ID ${event.slaveId}`);
        });
        setSubscription(sub);
      } catch (e: any) {
        addLog(`Error starting scan: ${e.message}`);
        Alert.alert('Scan Start Error', e.message);
      }
    }
  };

  const toggleSlave = async () => {
    if (isAdvertising) {
      try {
        await BleModule.stopAdvertising();
        setIsAdvertising(false);
        addLog('Stopped advertising.');
      } catch (e: any) {
        addLog(`Error stopping advertising: ${e.message}`);
        Alert.alert('Advertising Stop Error', e.message);
      }
    } else {
      try {
        const randomId = Math.floor(Math.random() * 100);
        addLog(`Starting Slave (Broadcast) with ID ${randomId}...`);
        await BleModule.startAdvertising(randomId);
        setIsAdvertising(true);
        addLog('Started advertising successfully.');
      } catch (e: any) {
        addLog(`Error starting advertising: ${e.message}`);
        Alert.alert('Advertising Start Error', e.message);
      }
    }
  };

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
});
