export type LogEventPayload = {
  message: string;
};

export type NodeFoundEventPayload = {
  nodeId: string;
  index: number;
};

export type BleErrorEventPayload = {
  message: string;
  code: string;
};

export type NodeAckedEventPayload = {
  index: number;
};

export type BleModuleEvents = {
  onNodeFound: (params: NodeFoundEventPayload) => void;
  onBleError: (params: BleErrorEventPayload) => void;
  onNodeAcked: (params: NodeAckedEventPayload) => void;
  onLog: (params: LogEventPayload) => void;
};
