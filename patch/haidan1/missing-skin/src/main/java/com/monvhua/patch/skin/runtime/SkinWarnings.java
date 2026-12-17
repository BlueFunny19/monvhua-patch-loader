package com.monvhua.patch.skin.runtime;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;

import com.monvhua.patch.PatchSwitches;

public final class SkinWarnings {

    private static final Set<String> MISSING_FILES = ConcurrentHashMap.newKeySet();

    private SkinWarnings() {
    }

    public static void warnMissing(Logger logger, String message, String fileName) {
        if (!PatchSwitches.enabled("skin")) {
            MISSING_FILES.remove(fileName);
            logger.warn(message, fileName);
        } else if (MISSING_FILES.add(fileName)) {
            logger.warn(message, fileName);
        }
    }

    public static void markLoaded(String fileName) {
        MISSING_FILES.remove(fileName);
    }
}
