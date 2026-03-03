export type PacketReceivedEventPayload = {
  slaveId: number;
};

export type BleErrorEventPayload = {
  message: string;
  code: string;
};

export type BleModuleEvents = {
  onPacketReceived: (params: PacketReceivedEventPayload) => void;
  onBleError: (params: BleErrorEventPayload) => void;
};
