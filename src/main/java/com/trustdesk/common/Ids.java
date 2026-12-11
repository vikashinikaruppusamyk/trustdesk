package com.trustdesk.common;

import java.util.UUID;

public final class Ids {

    private Ids() {}

    /** Readable prefixed id, e.g. {@code run_3f2a9c1e5b7d}. */
    public static String newId(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }
}
