import { registerWebModule, NativeModule } from 'expo';

import { ChangeEventPayload } from './BleModule.types';

type BleModuleEvents = {
  onChange: (params: ChangeEventPayload) => void;
}

class BleModule extends NativeModule<BleModuleEvents> {
  PI = Math.PI;
  async setValueAsync(value: string): Promise<void> {
    this.emit('onChange', { value });
  }
  hello() {
    return 'Hello world! 👋';
  }
};

export default registerWebModule(BleModule, 'BleModule');
