package com.ideacapsule.app.backup;

import java.io.IOException;
import java.io.InputStream;

/** Extension point for a future explicitly configured WebDAV backup transport. */
public interface WebDavBackupTransport {
    /** Uploads an IdeaCapsule JSON backup. The caller owns the input stream. */
    void upload(String remoteName, InputStream backup) throws IOException;

    /** Opens an IdeaCapsule JSON backup. The caller owns the returned input stream. */
    InputStream download(String remoteName) throws IOException;
}
