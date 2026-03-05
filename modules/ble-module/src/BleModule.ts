import { NativeModule, requireNativeModule } from 'expo';

import { BleModuleEvents } from './BleModule.types';

declare class BleModule extends NativeModule<BleModuleEvents> {
  requestPermissions(): Promise<boolean>;
  isExtendedAdvertisingSupported(): Promise<boolean>;
  isBluetoothEnabled(): Promise<boolean>;
  requestEnableBluetooth(): Promise<boolean>;
  startHubFlow(sessionId: string, startedAt: number, endsAt: number, nodeCount: number): Promise<boolean>;
  stopHubFlow(): Promise<boolean>;
  startNodeFlow(sessionId: string, myIdHash: string, bitmapIndex: number): Promise<boolean>;
  stopNodeFlow(): Promise<boolean>;
}

// This call loads the native module object from the JSI.
export default requireNativeModule<BleModule>('BleModule');
