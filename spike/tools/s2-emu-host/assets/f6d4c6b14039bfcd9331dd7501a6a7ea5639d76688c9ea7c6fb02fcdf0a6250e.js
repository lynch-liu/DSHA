// S-2-EMU page script (t15). Loaded as ./assets/<sha256>.js (hashed name
// injected by build.ps1). Reaches the engine-side HTTP endpoint through the
// S2Bridge JS interface and renders the result into #root, so one CDP capture
// proves both the resource load and the bridge round-trip.
(async function () {
  const root = document.getElementById('root');
  try {
    const app = JSON.parse(window.S2Bridge.enginePing());
    const engine = JSON.parse(window.S2Bridge.engineFetch('/api/engine-pong'));
    root.textContent = JSON.stringify({ app: app, engine: engine });
  } catch (e) {
    root.textContent = 'page-error: ' + e;
  }
})();
