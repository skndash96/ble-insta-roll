import { requireNativeView } from 'expo';
import * as React from 'react';

import { BleModuleViewProps } from './BleModule.types';

const NativeView: React.ComponentType<BleModuleViewProps> =
  requireNativeView('BleModule');

export default function BleModuleView(props: BleModuleViewProps) {
  return <NativeView {...props} />;
}
