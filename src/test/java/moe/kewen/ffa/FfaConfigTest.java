package moe.kewen.ffa;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class FfaConfigTest {
    private FfaConfig valid() {
        FfaConfig config = new FfaConfig();
        config.guns.add(new FfaConfig.Gun("tacz:m4a1", "AUTO", 30));
        return config;
    }

    @Test void validDefaultsWithKnownGun() { assertDoesNotThrow(() -> valid().validate()); }
    @Test void enabledAutoStartHonorsPlayerThreshold() {
        FfaConfig config = valid();
        assertFalse(config.shouldAutoStart(1));
        assertTrue(config.shouldAutoStart(2));
        assertTrue(config.shouldAutoStart(64));
    }
    @Test void disabledAutoStartNeverStartsAtAnyPlayerCount() {
        FfaConfig config = valid(); config.autoStartEnabled = false;
        assertDoesNotThrow(config::validate);
        assertFalse(config.shouldAutoStart(0));
        assertFalse(config.shouldAutoStart(2));
        assertFalse(config.shouldAutoStart(64));
    }
    @Test void automaticPoolDoesNotRequireManualGuns() {
        assertDoesNotThrow(() -> new FfaConfig().validate());
    }
    @Test void rejectsEmptyManualGunPool() {
        FfaConfig config = new FfaConfig(); config.autoGunPool = false;
        assertThrows(IllegalArgumentException.class, config::validate);
    }
    @Test void rejectsInvalidBlacklist() {
        FfaConfig config = valid(); config.gunBlacklist.add("invalid");
        assertThrows(IllegalArgumentException.class, config::validate);
        config = valid(); config.attachmentBlacklist.add("../../bad");
        assertThrows(IllegalArgumentException.class, config::validate);
    }
    @Test void rejectsMagazineAttachmentsAndDuplicateSlots() {
        FfaConfig config = valid(); config.attachmentTypes.add("EXTENDED_MAG");
        assertThrows(IllegalArgumentException.class, config::validate);
        config = valid(); config.attachmentTypes.add("SCOPE");
        assertThrows(IllegalArgumentException.class, config::validate);
    }
    @Test void rejectsInvalidGunAndMagazine() {
        FfaConfig config = valid(); config.guns.get(0).id = "../../invalid";
        assertThrows(IllegalArgumentException.class, config::validate);
        config = valid(); config.guns.get(0).magazine = 0;
        assertThrows(IllegalArgumentException.class, config::validate);
    }
    @Test void rejectsNegativeProtectionAndNonpositiveRound() {
        FfaConfig config = valid(); config.spawnProtectionSeconds = -1;
        assertThrows(IllegalArgumentException.class, config::validate);
        config = valid(); config.roundSeconds = 0;
        assertThrows(IllegalArgumentException.class, config::validate);
    }
}
