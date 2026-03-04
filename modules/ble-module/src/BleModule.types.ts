export type LogEventPayload = {
  message: string;
};

export type SlaveFoundEventPayload = {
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
  onSlaveFound: (params: SlaveFoundEventPayload) => void;
  onBleError: (params: BleErrorEventPayload) => void;
  onSlaveAcked: (params: SlaveAckedEventPayload) => void;
  onLog: (params: LogEventPayload) => void;
};
