package com.ideacapsule.app.sharing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AttachmentFilesTest {
    @Test
    public void replacesPathSeparatorsAndControlsInDisplayName() {
        assertEquals(".._目录_附件_.png", AttachmentFiles.cleanDisplayName("../目录\\附件\n.png"));
        assertEquals("附件", AttachmentFiles.cleanDisplayName(".."));
    }

    @Test
    public void truncatesLongUnicodeNameAndPreservesExtension() {
        String longName = "\uD83D\uDCCE".repeat(200) + ".pdf";
        String safe = AttachmentFiles.cleanDisplayName(longName);
        assertEquals(160, safe.codePointCount(0, safe.length()));
        assertTrue(safe.endsWith(".pdf"));
        assertTrue(Character.isLowSurrogate(safe.charAt(safe.length() - 5)));
    }
}
