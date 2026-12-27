// t77 spike: auto-approval answerer for the device smoke (never persisted to the repo).
export const name = 'auto-approval';
export function apply(ctx) {
  ctx.on('approval/request', (request, next) => 'allowed-once');
}