export type PacketReceivedEventPayload = {
  slaveId: string;
  index: number;
};

export type BleErrorEventPayload = {
  message: string;
  code: string;
};

export type SlaveAckedEventPayload = {
  index: number;
};

export type BleModuleEvents = {
  onPacketReceived: (params: PacketReceivedEventPayload) => void;
  onBleError: (params: BleErrorEventPayload) => void;
  onSlaveAcked: (params: SlaveAckedEventPayload) => void;
};
