// registry.mjs — 驱动注册表（QA-T2 / QA-T4 / QA-T6）
//
// --device 决定派发到哪个驱动。mock：LLM 全 mock（D-QA-1）；
// emulator：模拟器 adb 驱动（uiautomator 功能面 + CDP 像素面 + run-as 插件树），QA-T4 落地；
// real：真机驱动（OnePlus 7T Pro，复用 emulator 基座 + L5 首启专项，R7 pm clear 门控），QA-T6 落地。
import { UsageError } from '../spec.mjs';
import { createMockDevice } from './mock.mjs';
import { createEmulatorDriver } from './emulator.mjs';
import { createRealDriver } from './real.mjs';
import { createHostEngineDriver } from './host-engine.mjs';

const BUILDERS = {
  mock: (opts) => createMockDevice(opts),
  emulator: (opts) => createEmulatorDriver(opts),
  real: (opts) => createRealDriver(opts),
  'host-engine': (opts) => createHostEngineDriver(opts),
};

export const AVAILABLE_DEVICES = Object.keys(BUILDERS);

export function createDevice(name, opts = {}) {
  const builder = BUILDERS[name];
  if (!builder) {
    throw new UsageError(
      `未知设备/驱动 "${name}"（已实现：${AVAILABLE_DEVICES.join(', ')}）`,
    );
  }
  return builder(opts);
}
