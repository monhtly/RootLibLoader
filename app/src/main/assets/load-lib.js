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
        var hasPluginLoad = mod.findExportByName('UnityPluginLoad');
        var hasVersion = mod.findExportByName('timescale_version');
        console.log('[RootLibLoader] exports: UnityPluginLoad=' + (hasPluginLoad ? 'yes' : 'no') + ' timescale_version=' + (hasVersion ? 'yes' : 'no'));
        console.log('[RootLibLoader] NOTE: the timescale mod waits ~25 seconds after loading before it kicks in — that is normal, wait for it.');
    } catch (e) {
        console.log('[RootLibLoader] FAILED to load ' + path + ': ' + e);
        console.log('[RootLibLoader] If this says FAILED, the .so never loaded — check the file is really at ' + path + ' and tell Flint the exact error above.');
    }
})();
