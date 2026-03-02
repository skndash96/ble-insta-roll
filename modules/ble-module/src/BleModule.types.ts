export type PacketReceivedEventPayload = {
  slaveId: number;
};

export type BleModuleEvents = {
  onPacketReceived: (params: PacketReceivedEventPayload) => void;
};
