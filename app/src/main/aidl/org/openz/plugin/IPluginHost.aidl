package org.openz.plugin;

import android.os.ParcelFileDescriptor;

/**
 * Services OpenZ offers to a plugin. Passed to IPlugin.onLoad, valid until OpenZ unbinds.
 * Every method is callable from any thread of the plugin process.
 */
interface IPluginHost {

    /** API version of the host. Plugins must refuse to run on an older host. */
    int hostApiVersion() = 1;

    /** OpenZ version name, e.g. "1.2.0". */
    String hostVersion() = 2;

    /** Shows a short message in OpenZ. */
    void toast(String message) = 3;

    /** Asks OpenZ to open a file or folder with its own viewer. */
    void openPath(String path) = 4;

    /** Read-only descriptor for a path OpenZ can read, or null. */
    ParcelFileDescriptor openRead(String path) = 5;

    /** Absolute path of a cache folder the plugin may write to. */
    String cacheDir() = 6;
}
