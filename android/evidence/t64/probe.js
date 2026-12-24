(function(){
  const out = {};
  out.localStorageType = typeof localStorage;
  out.localStorageNull = (localStorage === null);
  try { out.localStorageLen = localStorage.length; } catch (e) { out.localStorageErr = String(e); }
  try { out.localStorageKeysSample = Object.keys(localStorage).slice(0, 5); } catch (e) { out.localStorageKeysErr = String(e); }
  const m = document.querySelector('meta[http-equiv="Content-Security-Policy"]');
  out.cspMetaPresent = !!m;
  if (m) {
    out.cspMetaContent = m.content;
    out.cspMetaWellFormed = m.content.startsWith('default-src') && !m.content.includes('">');
  }
  out.title = document.title;
  out.readyState = document.readyState;
  out.scriptsLoaded = document.scripts.length;
  return JSON.stringify(out);
})()
