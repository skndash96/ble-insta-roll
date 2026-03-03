import { NativeModule, requireNativeModule } from 'expo';

import { BleModuleEvents } from './BleModule.types';

declare class BleModule extends NativeModule<BleModuleEvents> {
  requestPermissions(): Promise<boolean>;
  isExtendedAdvertisingSupported(): Promise<boolean>;
  startAdvertising(slaveId: number): Promise<boolean>;
  stopAdvertising(): Promise<boolean>;
  startScanning(): Promise<boolean>;
  stopScanning(): Promise<boolean>;
}

// This call loads the native module object from the JSI.
export default requireNativeModule<BleModule>('BleModule');
