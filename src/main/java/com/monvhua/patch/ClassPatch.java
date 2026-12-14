package com.monvhua.patch;

import org.objectweb.asm.tree.ClassNode;
import org.slf4j.event.Level;

/**
 * Applies method and field updates after Mixin has merged the target class.
 */
public interface ClassPatch {
    /**
     * Returns {@code true} after applying the patch, or {@code false} without changing the target.
     */
    boolean apply(ClassNode target);

    static Level detailLevel() {
        return Boolean.getBoolean("monvhua.patch.verbose") ? Level.INFO : Level.DEBUG;
    }
}
