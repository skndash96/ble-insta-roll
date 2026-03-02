// Reexport the native module. On web, it will be resolved to BleModule.web.ts
// and on native platforms to BleModule.ts
export { default } from './src/BleModule';
export { default as BleModuleView } from './src/BleModuleView';
export * from  './src/BleModule.types';
