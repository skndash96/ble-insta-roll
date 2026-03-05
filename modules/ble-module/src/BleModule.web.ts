import { registerWebModule, NativeModule } from 'expo';

import { BleModuleEvents } from './BleModule.types';

class BleModule extends NativeModule<BleModuleEvents> {
  async requestPermissions(): Promise<boolean> {
    return false;
  }
  async isExtendedAdvertisingSupported(): Promise<boolean> {
    return false;
  }
  async startHubFlow(sessionId: string, startedAt: number, endsAt: number, nodeCount: number): Promise<boolean> {
    throw new Error('BleModule is not supported on web');
  }
  async stopHubFlow(): Promise<boolean> {
    return true;
  }
  async startNodeFlow(sessionId: string, myIdHash: string, bitmapIndex: number): Promise<boolean> {
    throw new Error('BleModule is not supported on web');
  }
  async stopNodeFlow(): Promise<boolean> {
    return true;
  }
};

export default registerWebModule(BleModule, 'BleModule');
