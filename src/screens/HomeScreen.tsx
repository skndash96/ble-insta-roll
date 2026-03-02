import React, { useState } from 'react';
import { View, Text, Button, ScrollView, StyleSheet } from 'react-native';

export default function HomeScreen() {
  const [logs, setLogs] = useState<string[]>([]);

  const addLog = (message: string) => {
    setLogs((prev) => [...prev, `[${new Date().toLocaleTimeString()}] ${message}`]);
  };

  const startMaster = () => {
    addLog('Starting Master (Scan)...');
    // Implement NativeBleModule scanning here in Phase 3
  };

  const startSlave = () => {
    addLog('Starting Slave (Broadcast)...');
    // Implement NativeBleModule advertising here in Phase 3
  };

  return (
    <View style={styles.container}>
      <View style={styles.buttonContainer}>
        <Button title="Start Master (Scan)" onPress={startMaster} />
        <View style={styles.spacer} />
        <Button title="Start Slave (Broadcast)" onPress={startSlave} />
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
