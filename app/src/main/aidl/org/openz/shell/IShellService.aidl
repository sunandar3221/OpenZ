package org.openz.shell;

import android.os.ParcelFileDescriptor;

/**
 * Runs inside a process started by Shizuku (shell/root uid). File APIs used here see
 * the parts of the file system a normal app process cannot reach.
 */
interface IShellService {

    /** Reserved by Shizuku: called when the service is replaced or unbound. */
    void destroy() = 16777114;

    /** One line per child: "d|f \t size \t mtimeMillis \t name". */
    String[] list(String path) = 1;

    /** Read-only descriptor for [path], or null when the shell cannot open it. */
    ParcelFileDescriptor openRead(String path) = 2;

    /** Write descriptor for [path]; the shell creates missing parent directories. */
    ParcelFileDescriptor openWrite(String path, boolean append) = 3;

    /** Recursive mkdir. */
    boolean makeDirs(String path) = 4;

    /** Recursive delete of a file or directory. */
    boolean delete(String path) = 5;

    /** Renames within the same file system. */
    boolean rename(String from, String to) = 6;

    /** Existence check, the only way the app can probe protected paths. */
    boolean exists(String path) = 7;
}
