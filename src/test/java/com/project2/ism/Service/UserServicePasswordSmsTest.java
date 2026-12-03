package com.project2.ism.Service;

import com.project2.ism.Model.Users.User;
import com.project2.ism.Repository.FranchiseRepository;
import com.project2.ism.Repository.MerchantRepository;
import com.project2.ism.Repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** The "password changed" SMS is asked for after a password was really changed, and only then. */
class UserServicePasswordSmsTest {

    private UserRepository users;
    private PasswordSmsService sms;
    private UserService service;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        sms = mock(PasswordSmsService.class);
        service = new UserService(users, mock(MerchantRepository.class), mock(FranchiseRepository.class), mock(MailService.class));
        service.setPasswordSms(sms);
    }

    private User userWithPassword(String raw) {
        User u = new User();
        u.setEmail("m@x.com");
        u.setRole("MERCHANT");
        u.setFirstLogin(false);
        u.setPassword(new BCryptPasswordEncoder().encode(raw));
        u.setPasswordExpiryDate(LocalDateTime.now().plusDays(30));
        return u;
    }

    @Test
    void normalPasswordChange_asksForTheSms() {
        when(users.findByEmail("m@x.com")).thenReturn(Optional.of(userWithPassword("Old@1234")));

        assertEquals(UserService.ChangePasswordStatus.SUCCESS,
                service.changePassword("m@x.com", "Old@1234", "New@5678", false));

        verify(sms).notifyPasswordChanged("m@x.com");
    }

    @Test
    void wrongCurrentPassword_orSamePassword_sendsNothing() {
        when(users.findByEmail("m@x.com")).thenReturn(Optional.of(userWithPassword("Old@1234")));

        assertEquals(UserService.ChangePasswordStatus.INVALID_CURRENT_PASSWORD,
                service.changePassword("m@x.com", "Wrong@1", "New@5678", false));
        assertEquals(UserService.ChangePasswordStatus.SAME_PASSWORD,
                service.changePassword("m@x.com", "Old@1234", "Old@1234", false));

        verifyNoInteractions(sms);
    }

    @Test
    void passwordResetByLink_asksForTheSms() {
        User u = userWithPassword("Old@1234");
        u.setResetToken("tok");
        u.setResetTokenExpiry(LocalDateTime.now().plusMinutes(10));
        when(users.findByResetToken("tok")).thenReturn(Optional.of(u));

        assertEquals(UserService.ResetStatus.SUCCESS, service.resetPassword("tok", "New@5678"));

        verify(sms).notifyPasswordChanged("m@x.com");
    }

    @Test
    void invalidResetToken_sendsNothing() {
        when(users.findByResetToken("bad")).thenReturn(Optional.empty());

        assertEquals(UserService.ResetStatus.INVALID, service.resetPassword("bad", "New@5678"));

        verifyNoInteractions(sms);
    }

    @Test
    void worksWithoutTheSmsService() {
        UserService plain = new UserService(users, mock(MerchantRepository.class), mock(FranchiseRepository.class), mock(MailService.class));
        when(users.findByEmail("m@x.com")).thenReturn(Optional.of(userWithPassword("Old@1234")));

        assertEquals(UserService.ChangePasswordStatus.SUCCESS,
                plain.changePassword("m@x.com", "Old@1234", "New@5678", false));
    }
}
