import { registerWebModule, NativeModule } from 'expo';

import { BleModuleEvents } from './BleModule.types';

class BleModule extends NativeModule<BleModuleEvents> {
  async requestPermissions(): Promise<boolean> {
    return false;
  }
  async isExtendedAdvertisingSupported(): Promise<boolean> {
    return false;
  }
  async startMasterFlow(sessionId: string, startedAt: number, endsAt: number, slaveCount: number): Promise<boolean> {
    throw new Error('BleModule is not supported on web');
  }
  async stopMasterFlow(): Promise<boolean> {
    return true;
  }
  async startSlaveFlow(sessionId: string, myIdHash: string, bitmapIndex: number): Promise<boolean> {
    throw new Error('BleModule is not supported on web');
  }
  async stopSlaveFlow(): Promise<boolean> {
    return true;
  }
};

export default registerWebModule(BleModule, 'BleModule');
