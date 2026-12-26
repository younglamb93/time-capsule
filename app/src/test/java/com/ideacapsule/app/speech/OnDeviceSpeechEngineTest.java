package com.ideacapsule.app.speech;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.List;

public final class OnDeviceSpeechEngineTest {
    @Test
    public void selectsExactMandarinLocaleOverOtherInstalledVariants() {
        assertEquals("zh-CN", OnDeviceSpeechEngine.installedLanguage(
                List.of("zh-TW", "zh-Hans", "zh_CN", "en-US"), "zh-CN"));
    }

    @Test
    public void canUseInstalledSimplifiedMandarinModelWithExplicitScript() {
        assertEquals("cmn-Hans-CN", OnDeviceSpeechEngine.installedLanguage(
                List.of("zh-TW", "zh-Hans", "cmn-Hans-CN"), "zh-CN"));
    }

    @Test
    public void reportsMissingMandarinWhenOnlyOtherLanguagesAreInstalled() {
        assertNull(OnDeviceSpeechEngine.installedLanguage(
                List.of("en-US", "ja-JP", "yue-HK"), "zh-CN"));
    }
}
