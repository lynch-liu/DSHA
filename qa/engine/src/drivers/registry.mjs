// registry.mjs — 驱动注册表（QA-T2）
//
// --device 决定派发到哪个驱动。阶段 0 只有 mock（LLM 全 mock，D-QA-1）；
// 其余设备驱动（emulator/real 等）阶段 1 落地——此处显式报「未实现」，不静默。
import { UsageError } from '../spec.mjs';
import { createMockDevice } from './mock.mjs';

const BUILDERS = {
  mock: (opts) => createMockDevice(opts),
};

export const AVAILABLE_DEVICES = Object.keys(BUILDERS);

export function createDevice(name, opts = {}) {
  const builder = BUILDERS[name];
  if (!builder) {
    throw new UsageError(
      `未知设备/驱动 "${name}"（已实现：${AVAILABLE_DEVICES.join(', ')}；emulator/real 等驱动阶段 1 落地）`,
    );
  }
  return builder(opts);
}
