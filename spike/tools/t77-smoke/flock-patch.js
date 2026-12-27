import { createRequire } from 'node:module';
import { dirname, join } from 'node:path';
import { getSystemErrorName } from 'node:util';
let binding;
const androidFallback = async () => {
    if (process.platform === 'android') return;
    throw Object.assign(new Error(`flock is not supported on ${process.platform}-${process.arch}`), {
        code: 'ERR_FLOCK_UNSUPPORTED_PLATFORM',
        syscall: 'flock',
    });
};
function loadBinding() {
    if (binding) return binding;
    const { platform, arch } = process;
    if (platform !== 'linux' && platform !== 'darwin') {
        androidFallback();
        binding = { tryLock: (_fd, resolve) => resolve(0) };
        return binding;
    }
    let filename = 'system.node';
    if (platform === 'linux') {
        const report = process.report.getReport();
        filename = join(report.header.glibcVersionRuntime ? 'glibc' : 'musl', filename);
    }
    const require = createRequire(import.meta.url);
    const manifest = require.resolve(`@deepseek-ai/node-addon-system-${platform}-${arch}/package.json`);
    binding = require(join(dirname(manifest), 'bin', filename));
    return binding;
}
export async function tryLockExclusive(fd) {
    const errno = await new Promise((resolve) => {
        loadBinding().tryLock(fd, resolve);
    });
    if (errno === 0) return;
    const code = getSystemErrorName(-errno);
    throw Object.assign(new Error(`${code}: flock failed`), { code, errno, syscall: 'flock' });
}
