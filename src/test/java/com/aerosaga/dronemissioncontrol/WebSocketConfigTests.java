package com.aerosaga.dronemissioncontrol;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class WebSocketConfigTests {

    @Test
    void acceptsExplicitOriginsAndRejectsWildcardOrigins() {
        assertDoesNotThrow(() -> new WebSocketConfig(
                new String[] {"http://localhost:5173"}));

        assertThrows(IllegalArgumentException.class,
                () -> new WebSocketConfig(new String[] {"*"}));
    }
}
