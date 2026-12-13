package com.metait.sharercalibrebooks;

import com.metait.sharercalibrebooks.i18n.I18n;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class I18nTest {

    @Test
    void loadsFinnishDefaultAndSwitchesToEnglish() {
        I18n i18n = new I18n("fi");
        assertEquals("fi", i18n.getLanguageCode());
        assertTrue(i18n.get("button.startServer").contains("Käynnistä"));
        assertFalse(i18n.get("label.pin").startsWith("!"));
        assertEquals("Ei vielä yhdistettyjä laitteita", i18n.get("device.none"));
        assertEquals("Jaa valittu kirja tälle laitteelle", i18n.get("button.shareBookToDevice"));
        assertEquals("Luetaan kirjojen tietoja...", i18n.get("dialog.scanningBooks"));
        assertEquals("Laitteiden kirjatilanne...", i18n.get("button.deviceHistory"));
        assertEquals("Avaa loki", i18n.get("button.openLog"));
        assertFalse(i18n.get("button.copyAllLog").startsWith("!"));
        assertFalse(i18n.get("button.copySelectedLog").startsWith("!"));
        assertFalse(i18n.get("dialog.logTitle").startsWith("!"));
        assertFalse(i18n.get("delivery.transferring").startsWith("!"));
        assertFalse(i18n.get("dialog.deviceHistoryTitle").startsWith("!"));
        assertFalse(i18n.get("transfer.idle").startsWith("!"));
        assertFalse(i18n.get("transfer.timedOut", "Test").startsWith("!"));
        assertFalse(i18n.get("status.transferLocked").startsWith("!"));
        for (com.metait.sharercalibrebooks.model.ShareStatusFilter f :
                com.metait.sharercalibrebooks.model.ShareStatusFilter.values()) {
            assertFalse(i18n.get(f.i18nKey()).startsWith("!"), "Missing FI key: " + f.i18nKey());
        }
        assertTrue(i18n.loadHelpText().contains("KÄYTTÖOHJE"));
        assertTrue(i18n.loadHelpText().contains("7. POISTETUT KIRJAT"));

        i18n.setLanguage("en");
        assertEquals("en", i18n.getLanguageCode());
        assertEquals("Start Server", i18n.get("button.startServer"));
        assertEquals("One-Time PIN:", i18n.get("label.pin"));
        assertEquals("No connected devices yet", i18n.get("device.none"));
        assertEquals("Share Selected Book to This Device", i18n.get("button.shareBookToDevice"));
        assertEquals("Reading book information...", i18n.get("dialog.scanningBooks"));
        assertEquals("Device Book Status...", i18n.get("button.deviceHistory"));
        assertEquals("Open Log", i18n.get("button.openLog"));
        assertFalse(i18n.get("button.copyAllLog").startsWith("!"));
        assertFalse(i18n.get("button.copySelectedLog").startsWith("!"));
        assertFalse(i18n.get("dialog.logTitle").startsWith("!"));
        assertFalse(i18n.get("delivery.transferring").startsWith("!"));
        assertFalse(i18n.get("dialog.deviceHistoryTitle").startsWith("!"));
        assertFalse(i18n.get("transfer.idle").startsWith("!"));
        assertFalse(i18n.get("transfer.timedOut", "Test").startsWith("!"));
        assertFalse(i18n.get("status.transferLocked").startsWith("!"));
        for (com.metait.sharercalibrebooks.model.ShareStatusFilter f :
                com.metait.sharercalibrebooks.model.ShareStatusFilter.values()) {
            assertFalse(i18n.get(f.i18nKey()).startsWith("!"), "Missing EN key: " + f.i18nKey());
        }
        assertTrue(i18n.loadHelpText().contains("USER GUIDE"));
        assertTrue(i18n.loadHelpText().contains("7. DELETED BOOKS"));

        for (String lang : java.util.List.of("de", "sv", "fr", "es")) {
            i18n.setLanguage(lang);
            assertEquals(lang, i18n.getLanguageCode());
            assertFalse(i18n.get("button.startServer").startsWith("!"), "Missing startServer for " + lang);
            assertFalse(i18n.get("label.pin").startsWith("!"), "Missing pin for " + lang);
            assertFalse(i18n.get("device.none").startsWith("!"), "Missing device.none for " + lang);
            assertFalse(i18n.get("button.shareBookToDevice").startsWith("!"), "Missing shareBookToDevice for " + lang);
            assertFalse(i18n.get("dialog.scanningBooks").startsWith("!"), "Missing scanningBooks for " + lang);
            assertFalse(i18n.get("button.deviceHistory").startsWith("!"), "Missing deviceHistory for " + lang);
            assertFalse(i18n.get("button.openLog").startsWith("!"), "Missing openLog for " + lang);
            assertFalse(i18n.get("delivery.transferring").startsWith("!"), "Missing transferring for " + lang);
            assertFalse(i18n.get("transfer.timedOut", "Test").startsWith("!"), "Missing timedOut for " + lang);
            assertFalse(i18n.get("status.transferLocked").startsWith("!"), "Missing transferLocked for " + lang);
            for (com.metait.sharercalibrebooks.model.ShareStatusFilter f :
                    com.metait.sharercalibrebooks.model.ShareStatusFilter.values()) {
                assertFalse(i18n.get(f.i18nKey()).startsWith("!"), "Missing " + lang + " key: " + f.i18nKey());
            }
            String help = i18n.loadHelpText();
            assertFalse(help.isBlank(), "Help text blank for " + lang);
            assertTrue(help.contains("SHARECALIBREBOOKS"), "Unexpected help header for " + lang);
        }
    }
}
