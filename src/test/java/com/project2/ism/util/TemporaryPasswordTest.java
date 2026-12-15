package com.project2.ism.util;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TemporaryPasswordTest {

    @Test
    void everyPasswordHasTwelveCharactersAndAllFourKinds() {
        for (int i = 0; i < 200; i++) {
            String p = TemporaryPassword.generate();
            assertEquals(12, p.length());
            assertTrue(p.chars().anyMatch(Character::isUpperCase), p);
            assertTrue(p.chars().anyMatch(Character::isLowerCase), p);
            assertTrue(p.chars().anyMatch(Character::isDigit), p);
            assertTrue(p.chars().anyMatch(c -> "@#$%&*!?".indexOf(c) >= 0), p);
        }
    }

    @Test
    void passwordsDoNotRepeat() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 500; i++) {
            assertTrue(seen.add(TemporaryPassword.generate()));
        }
    }

    @Test
    void thePasswordMatchesTheLoginPasswordRule() {
        // same rule as UserDetails.loginPassword: 8+ chars, upper, lower and a special character
        String rule = "^(?=.*[a-z])(?=.*[A-Z])(?=.*[!@#$%^&*()_+\\-={}\\[\\]:;\"'<>,.?/~`]).{8,}$";
        for (int i = 0; i < 100; i++) {
            assertTrue(TemporaryPassword.generate().matches(rule));
        }
    }
}
