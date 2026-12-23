const a = require("/data/local/tmp/hello-addon.node");
console.log("ADDON keys=" + Object.keys(a).join(","));
console.log("hello()=" + a.hello());
console.log("version()=" + a.version());
