import React, { useState, useEffect } from 'react';
import { View, Text, Button, ScrollView, StyleSheet } from 'react-native';
import BleModule from '../../modules/ble-module';
import { useNavigation } from '@react-navigation/native';
import { EventSubscription } from 'expo-modules-core';

export default function HomeScreen() {
  const [logs, setLogs] = useState<string[]>([]);
  const [isScanning, setIsScanning] = useState(false);
  const [isAdvertising, setIsAdvertising] = useState(false);
  const [subscription, setSubscription] = useState<EventSubscription | null>(null);

  useEffect(() => {
    const initBle = async () => {
      try {
        await BleModule.requestPermissions();
        addLog('BLE Permissions requested.');
      } catch (e: any) {
        addLog(`Permission error: ${e.message}`);
      }
    };
    initBle();

    return () => {
      // Cleanup on unmount
      if (isScanning) BleModule.stopScanning();
      if (isAdvertising) BleModule.stopAdvertising();
      if (subscription) subscription.remove();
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
      }
    }
  };

  return (
    <View style={styles.container}>
      <View style={styles.buttonContainer}>
        <Button 
          title={isScanning ? "Stop Master (Scan)" : "Start Master (Scan)"} 
          onPress={toggleMaster} 
          color={isScanning ? "red" : "#007AFF"}
        />
        <View style={styles.spacer} />
        <Button 
          title={isAdvertising ? "Stop Slave (Broadcast)" : "Start Slave (Broadcast)"} 
          onPress={toggleSlave}
          color={isAdvertising ? "red" : "#007AFF"} 
        />
      </View>

      <Text style={styles.logTitle}>Event Logs:</Text>
      <ScrollView style={styles.logContainer} contentContainerStyle={styles.logContent}>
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
  },
  logText: {
    fontFamily: 'monospace',
    fontSize: 12,
    marginBottom: 4,
    color: '#333',
  },
});
