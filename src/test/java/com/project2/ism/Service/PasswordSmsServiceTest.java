package com.project2.ism.Service;

import com.project2.ism.Model.ContactPerson;
import com.project2.ism.Model.Users.Franchise;
import com.project2.ism.Model.Users.Merchant;
import com.project2.ism.Model.Users.User;
import com.project2.ism.Repository.FranchiseRepository;
import com.project2.ism.Repository.MerchantRepository;
import com.project2.ism.Repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Password SMS: "changed" goes to the merchant / franchise mobile only when its SMS is active; the expiry reminder
 * is sent on each of the last five days (4, 3, 2, 1, 0 days left), once a day, and never to people without a mobile.
 */
class PasswordSmsServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 6);

    private UserRepository users;
    private MerchantRepository merchants;
    private FranchiseRepository franchises;
    private SurepassSmsService surepass;
    private PasswordSmsService service;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        merchants = mock(MerchantRepository.class);
        franchises = mock(FranchiseRepository.class);
        surepass = mock(SurepassSmsService.class);
        service = new PasswordSmsService(users, merchants, franchises, surepass);
        when(merchants.findByContactPerson_Email(anyString())).thenReturn(Optional.empty());
        when(franchises.findByContactPerson_Email(anyString())).thenReturn(Optional.empty());
    }

    private static User user(int id, String email, String role, LocalDateTime expiry) {
        User u = new User();
        u.setId(id);
        u.setEmail(email);
        u.setRole(role);
        u.setPasswordExpiryDate(expiry);
        return u;
    }

    private static ContactPerson contact(String email, String phone) {
        ContactPerson c = new ContactPerson();
        c.setEmail(email);
        c.setPhoneNumber(phone);
        return c;
    }

    private void merchantWithMobile(String email, String phone) {
        Merchant m = new Merchant();
        m.setContactPerson(contact(email, phone));
        when(merchants.findByContactPerson_Email(email)).thenReturn(Optional.of(m));
    }

    // ---------------------------------------------------------------- mobile number

    @Test
    void mobile_comesFromTheMerchantProfile_thenTheFranchiseProfile_elseNull() {
        merchantWithMobile("m@x.com", "9822011111");
        Franchise f = new Franchise();
        f.setContactPerson(contact("f@x.com", "9822022222"));
        when(franchises.findByContactPerson_Email("f@x.com")).thenReturn(Optional.of(f));

        assertEquals("9822011111", service.mobileFor("m@x.com"));
        assertEquals("9822022222", service.mobileFor("f@x.com"));
        assertNull(service.mobileFor("admin@x.com"));     // an admin has no profile, so no number
        assertNull(service.mobileFor(null));
    }

    @Test
    void mobile_isNull_whenTheLookupFails() {
        when(merchants.findByContactPerson_Email("boom@x.com")).thenThrow(new RuntimeException("db down"));
        assertNull(service.mobileFor("boom@x.com"));
    }

    // ---------------------------------------------------------------- password changed

    @Test
    void passwordChanged_sendsToTheMerchantMobile() {
        when(surepass.isActive(SurepassSmsService.PASSWORD_CHANGED)).thenReturn(true);
        when(users.findByEmail("m@x.com")).thenReturn(Optional.of(user(7, "m@x.com", "MERCHANT", null)));
        merchantWithMobile("m@x.com", "9822011111");
        LocalDateTime when = LocalDateTime.of(2026, 11, 26, 15, 30);

        service.sendPasswordChanged("m@x.com", when);

        ArgumentCaptor<String> ref = ArgumentCaptor.forClass(String.class);
        verify(surepass).sendPasswordChanged(eq("9822011111"), eq(when), ref.capture());
        assertTrue(ref.getValue().startsWith("PWD-CHANGE:7:"));
    }

    @Test
    void passwordChanged_doesNothing_whenTheSmsIsNotActive_orThereIsNoMobile() {
        when(surepass.isActive(SurepassSmsService.PASSWORD_CHANGED)).thenReturn(false);
        merchantWithMobile("m@x.com", "9822011111");
        service.sendPasswordChanged("m@x.com", LocalDateTime.now());
        verify(surepass, never()).sendPasswordChanged(any(), any(), any());

        when(surepass.isActive(SurepassSmsService.PASSWORD_CHANGED)).thenReturn(true);
        when(users.findByEmail("admin@x.com")).thenReturn(Optional.of(user(1, "admin@x.com", "ADMIN", null)));
        service.sendPasswordChanged("admin@x.com", LocalDateTime.now());
        verify(surepass, never()).sendPasswordChanged(any(), any(), any());
    }

    @Test
    void passwordChanged_neverThrows() {
        when(surepass.isActive(anyString())).thenThrow(new RuntimeException("boom"));
        assertDoesNotThrow(() -> service.sendPasswordChanged("m@x.com", LocalDateTime.now()));
        assertDoesNotThrow(() -> service.notifyPasswordChanged(null));
    }

    // ---------------------------------------------------------------- password expiry

    @Test
    void expiry_looksFromTodayUpToFourDaysAhead() {
        when(surepass.isActive(SurepassSmsService.PASSWORD_EXPIRY)).thenReturn(true);
        when(users.findByPasswordExpiryDateBetween(any(), any())).thenReturn(List.of());

        service.sendExpiryReminders(TODAY);

        verify(users).findByPasswordExpiryDateBetween(
                TODAY.atStartOfDay(), TODAY.plusDays(4).atTime(LocalTime.MAX));
    }

    @Test
    void expiry_sendsOneReminder_withTheDaysLeftCountedInCalendarDays() {
        when(surepass.isActive(SurepassSmsService.PASSWORD_EXPIRY)).thenReturn(true);
        when(surepass.sendPasswordExpiry(any(), anyLong(), any(), any())).thenReturn(true);
        // password expires on the 10th at 14:32; today is the 6th: 4 days left
        User u = user(7, "m@x.com", "MERCHANT", LocalDateTime.of(2026, 12, 10, 14, 32));
        when(users.findByPasswordExpiryDateBetween(any(), any())).thenReturn(List.of(u));
        merchantWithMobile("m@x.com", "9822011111");

        assertEquals(1, service.sendExpiryReminders(TODAY));

        verify(surepass).sendPasswordExpiry("9822011111", 4, LocalDate.of(2026, 12, 10), "PWD-EXPIRY:7:2026-12-06");
    }

    @Test
    void expiry_sendsOnEachOfTheLastFiveDays_withTheRightWords() {
        when(surepass.isActive(SurepassSmsService.PASSWORD_EXPIRY)).thenReturn(true);
        User u = user(7, "m@x.com", "MERCHANT", LocalDateTime.of(2026, 12, 10, 14, 32));
        when(users.findByPasswordExpiryDateBetween(any(), any())).thenReturn(List.of(u));
        merchantWithMobile("m@x.com", "9822011111");

        for (int day = 6; day <= 10; day++) {
            service.sendExpiryReminders(LocalDate.of(2026, 12, day));
        }

        long[] expected = {4, 3, 2, 1, 0};
        for (int i = 0; i < 5; i++) {
            verify(surepass).sendPasswordExpiry(eq("9822011111"), eq(expected[i]), eq(LocalDate.of(2026, 12, 10)),
                    eq("PWD-EXPIRY:7:2026-12-" + String.format("%02d", 6 + i)));
        }
    }

    @Test
    void expiry_skipsPeopleWithoutAMobile_andSystemLogins() {
        when(surepass.isActive(SurepassSmsService.PASSWORD_EXPIRY)).thenReturn(true);
        LocalDateTime soon = LocalDateTime.of(2026, 12, 8, 9, 0);
        when(users.findByPasswordExpiryDateBetween(any(), any())).thenReturn(List.of(
                user(1, "admin@x.com", "ADMIN", soon),          // no merchant / franchise profile
                user(2, "rzp@x.com", "RAZORPAY", soon),         // integration login
                user(3, "none@x.com", "MERCHANT", null)));      // never expires
        merchantWithMobile("rzp@x.com", "9822099999");

        assertEquals(0, service.sendExpiryReminders(TODAY));
        verify(surepass, never()).sendPasswordExpiry(any(), anyLong(), any(), any());
    }

    @Test
    void expiry_doesNothingAndSkipsTheDatabase_whenTheSmsIsNotActive() {
        when(surepass.isActive(SurepassSmsService.PASSWORD_EXPIRY)).thenReturn(false);

        assertEquals(0, service.sendExpiryReminders(TODAY));

        verifyNoInteractions(users);
    }

    @Test
    void expiry_oneBadUserDoesNotStopTheOthers() {
        when(surepass.isActive(SurepassSmsService.PASSWORD_EXPIRY)).thenReturn(true);
        LocalDateTime soon = LocalDateTime.of(2026, 12, 8, 9, 0);
        when(users.findByPasswordExpiryDateBetween(any(), any())).thenReturn(List.of(
                user(1, "a@x.com", "MERCHANT", soon), user(2, "b@x.com", "MERCHANT", soon)));
        merchantWithMobile("a@x.com", "9822011111");
        merchantWithMobile("b@x.com", "9822022222");
        when(surepass.sendPasswordExpiry(eq("9822011111"), anyLong(), any(), any())).thenThrow(new RuntimeException("boom"));
        when(surepass.sendPasswordExpiry(eq("9822022222"), anyLong(), any(), any())).thenReturn(true);

        assertEquals(1, service.sendExpiryReminders(TODAY));
    }

    @Test
    void dailyJob_neverThrows() {
        when(surepass.isActive(anyString())).thenThrow(new RuntimeException("boom"));
        assertDoesNotThrow(() -> service.dailyExpiryReminders());
    }
}
