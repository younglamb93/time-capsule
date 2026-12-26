package com.ideacapsule.app.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

import java.io.IOException;
import java.io.StringReader;

public class BackupManagerTest {
    @Test
    public void markdownHeadingStaysOnOneLineAndEscapesSyntax() {
        assertEquals("题目\\# \\[网页\\]\\(https://example\\.com\\)",
                BackupManager.oneLine("题目#\n[网页](https://example.com)"));
    }

    @Test
    public void guardsEscapedQuotesAcrossSeparateReads() throws IOException {
        String json = "{\"text\":\"标题\\\"\\\\内容\",\"done\":false}";
        try (BackupManager.GuardedReader reader = new BackupManager.GuardedReader(new StringReader(json))) {
            StringBuilder actual = new StringBuilder();
            char[] buffer = new char[3];
            int count;
            while ((count = reader.read(buffer)) != -1) {
                actual.append(buffer, 0, count);
            }
            assertEquals(json, actual.toString());
        }
    }

    @Test
    public void rejectsOversizedQuotedTokenBeforeParsing() {
        String json = "\"" + "a".repeat(3_145_729) + "\"";
        assertThrows(IOException.class, () -> {
            try (BackupManager.GuardedReader reader = new BackupManager.GuardedReader(new StringReader(json))) {
                char[] buffer = new char[4096];
                while (reader.read(buffer) != -1) {
                    // Consume the buffer without accumulating the token.
                }
            }
        });
    }
}
