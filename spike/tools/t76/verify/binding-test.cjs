const stage = "C:/LOCAL/DSHA/repo/android/build/payload-staging";
process.chdir(stage);
try {
  const m = require(stage + "/node_modules/node-addon-require-builtin-win32-x64-msvc");
  console.log("LOADED OK", JSON.stringify(m.getBindingInfo()));
} catch (e) {
  console.log("ERR:", e.message);
  console.log("ATTEMPTS:", JSON.stringify(e.attempts, null, 1));
}