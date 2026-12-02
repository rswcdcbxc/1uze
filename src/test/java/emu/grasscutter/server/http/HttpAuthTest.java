package emu.grasscutter.server.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import emu.grasscutter.config.ConfigContainer.Gm;
import emu.grasscutter.config.ConfigContainer.WebAuth;
import emu.grasscutter.utils.JsonUtils;
import org.junit.jupiter.api.Test;

/**
 * Covers the shared password gate: both the console and the GM panel go through it, so a regression
 * here reopens both.
 */
class HttpAuthTest {
    private static WebAuth options(String password) {
        var options = new WebAuth();
        options.enabled = true;
        options.password = password;
        return options;
    }

    private static HttpAuth auth(String password) {
        return HttpAuth.of(options(password));
    }

    @Test
    void rightPasswordGivesAWorkingToken() {
        var auth = auth("secret");
        var token = auth.login("1.2.3.4", "secret");
        assertNotNull(token);
        assertTrue(auth.isValid(token));

        auth.logout(token);
        assertFalse(auth.isValid(token));
    }

    @Test
    void wrongOrMissingPasswordIsRefused() {
        var auth = auth("secret");
        assertNull(auth.login("1.2.3.4", "Secret"));
        assertNull(auth.login("1.2.3.4", null));
        assertFalse(auth.isValid(null));
        assertFalse(auth.isValid("made-up"));
    }

    @Test
    void unsetOrBlankPasswordNeverAuthenticates() {
        for (var configured : new String[] {null, "", "  "}) {
            var auth = auth(configured);
            assertNull(auth.login("1.2.3.4", ""));
            assertNull(auth.login("1.2.3.4", "mechen618"));
            assertNull(auth.login("1.2.3.4", null));
        }
    }

    @Test
    void consoleIsDisabledAndHasNoCredentialByDefault() {
        var options = new WebAuth();
        assertFalse(options.enabled);
        assertNull(options.effectivePassword());

        var json = JsonUtils.encode(options);
        assertFalse(json.contains("password"), json);
        assertTrue(json.contains("enabled"), json);
    }

    @Test
    void disabledSurfaceRefusesEvenAnExplicitPassword() {
        var options = new WebAuth();
        options.password = "secret";
        assertNull(HttpAuth.of(options).login("1.2.3.4", "secret"));
    }

    @Test
    void configuredPasswordIsTheOnlyAcceptedCredential() {
        var auth = auth("secret");
        assertNull(auth.login("1.2.3.4", "mechen618"));
        assertNotNull(auth.login("1.2.3.4", "secret"));
    }

    @Test
    void fiveWrongPasswordsLockOnlyThatAddress() {
        var auth = auth("secret");
        for (int i = 0; i < 5; i++) assertNull(auth.login("1.2.3.4", "wrong"));
        assertTrue(auth.isLockedOut("1.2.3.4"));
        assertFalse(auth.isLockedOut("5.6.7.8"));
    }

    @Test
    void expiredSessionIsRejected() {
        var auth = new HttpAuth(true, "secret", 0);
        var token = auth.login("1.2.3.4", "secret");
        // A zero-hour session expires as soon as the clock moves past the login instant.
        long until = System.currentTimeMillis() + 5;
        while (System.currentTimeMillis() <= until) Thread.onSpinWait();
        assertFalse(auth.isValid(token));
    }

    @Test
    void gmPanelIsOffOnItsOwnPortByDefault() {
        var gm = new Gm();
        assertFalse(gm.enabled);
        assertEquals(8090, gm.bindPort);
        assertNull(gm.effectivePassword(), "a blank password means one is generated per start");

        var json = JsonUtils.encode(gm);
        assertTrue(json.contains("bindPort"), json);
        assertTrue(json.contains("enabled"), json);
    }
}
