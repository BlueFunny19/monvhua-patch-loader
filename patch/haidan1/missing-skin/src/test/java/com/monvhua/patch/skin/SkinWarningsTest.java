package com.monvhua.patch.skin;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.slf4j.Logger;

import com.monvhua.patch.skin.runtime.SkinWarnings;

class SkinWarningsTest {

    @Test
    void warnsOncePerFileUntilThatFileLoads() {
        var warnings = new ArrayList<List<Object>>();
        var logger = (Logger) Proxy.newProxyInstance(Logger.class.getClassLoader(), new Class<?>[] { Logger.class },
                (proxy, method, arguments) -> {
                    if (method.getName().equals("warn")) {
                        warnings.add(List.of(arguments));
                    }
                    return null;
                });
        var message = "Skin data not found for: {}";
        var firstFile = "first.png";
        var secondFile = "second.png";

        try {
            SkinWarnings.warnMissing(logger, message, firstFile);
            SkinWarnings.warnMissing(logger, message, firstFile);
            SkinWarnings.warnMissing(logger, message, secondFile);
            SkinWarnings.markLoaded(firstFile);
            SkinWarnings.warnMissing(logger, message, secondFile);
            SkinWarnings.warnMissing(logger, message, firstFile);
            SkinWarnings.warnMissing(logger, message, firstFile);

            var expectedWarnings = List.of(List.of(message, firstFile), List.of(message, secondFile),
                    List.of(message, firstFile));
            assertEquals(expectedWarnings, warnings);
        } finally {
            SkinWarnings.markLoaded(firstFile);
            SkinWarnings.markLoaded(secondFile);
        }
    }
}
