// RootLibLoader — load-lib.js
// Loads a mod .so into the already-running game via Frida.
// The .so is pushed to /data/local/tmp/libmod.so by root-load.bat
// (or copied there by hand for the on-Quest route).
// Frida 17 only. No static Module.* calls except Module.load.
(function () {
    var path = '/data/local/tmp/libmod.so';
    try {
        var mod = Module.load(path);
        console.log('[RootLibLoader] OK loaded ' + path + ' base=' + mod.base);
    } catch (e) {
        console.log('[RootLibLoader] FAILED to load ' + path + ': ' + e);
    }
})();
