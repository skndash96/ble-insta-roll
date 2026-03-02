import * as React from 'react';

import { BleModuleViewProps } from './BleModule.types';

export default function BleModuleView(props: BleModuleViewProps) {
  return (
    <div>
      <iframe
        style={{ flex: 1 }}
        src={props.url}
        onLoad={() => props.onLoad({ nativeEvent: { url: props.url } })}
      />
    </div>
  );
}
