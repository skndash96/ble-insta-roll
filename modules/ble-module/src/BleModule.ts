import { NativeModule, requireNativeModule } from 'expo';

import { BleModuleEvents } from './BleModule.types';

declare class BleModule extends NativeModule<BleModuleEvents> {
  requestPermissions(): Promise<boolean>;
  isExtendedAdvertisingSupported(): Promise<boolean>;
  startMasterFlow(sessionId: string, startedAt: number, endsAt: number, slaveCount: number): Promise<boolean>;
  stopMasterFlow(): Promise<boolean>;
  startSlaveFlow(sessionId: string, myIdHash: string, bitmapIndex: number): Promise<boolean>;
  stopSlaveFlow(): Promise<boolean>;
}

// This call loads the native module object from the JSI.
export default requireNativeModule<BleModule>('BleModule');
