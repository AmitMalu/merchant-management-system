package com.project2.ism.WebConfig;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.project2.ism.Controller.UserController;
import com.project2.ism.Model.Users.User;
import com.project2.ism.Repository.UserRepository;
import com.project2.ism.Security.JwtAuthFilter;
import com.project2.ism.Service.AdminServices.AdminService;
import com.project2.ism.Service.Employee.EmployeeSessionGuard;
import com.project2.ism.Service.Employee.ShiftPolicyService;
import com.project2.ism.Service.JwtService;
import com.project2.ism.Service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Who may call the two endpoints that create accounts. Real security rules and JWT filter; no database. */
@SpringJUnitWebConfig(AccountCreationAccessTest.Config.class)
// the last two only satisfy the mocked JwtService's @Value fields
@TestPropertySource(properties = {"app.cors.allowed-origin=http://localhost",
        "jwt.expiration=3600000", "jwt.secret=test-only-value"})
class AccountCreationAccessTest {

    private static final String SIGNUP = "/users/signup";
    private static final String SYSTEM_USER = "/users/create-system-user";

    @Configuration
    @EnableWebMvc
    @Import({SecurityConfig.class, JwtAuthFilter.class, UserController.class})
    static class Config {
        @Bean JwtService jwtService() { return mock(JwtService.class); }
        @Bean UserService userService() { return mock(UserService.class); }
        @Bean UserRepository userRepository() { return mock(UserRepository.class); }
        @Bean AdminService adminService() { return mock(AdminService.class); }
        @Bean ShiftPolicyService shiftPolicyService() { return mock(ShiftPolicyService.class); }
        @Bean EmployeeSessionGuard employeeSessionGuard() { return mock(EmployeeSessionGuard.class); }
        @Bean ObjectMapper objectMapper() { return new ObjectMapper(); }
    }

    @Autowired WebApplicationContext context;
    @Autowired JwtService jwtService;
    @Autowired UserService userService;
    @Autowired UserRepository userRepository;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        Mockito.reset(jwtService, userService, userRepository);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private static MockHttpServletRequestBuilder create(String path) {
        return post(path).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"new@example.test\",\"password\":\"Test-only-1\",\"role\":\"SUPER_ADMIN\"}");
    }

    private void signedInAs(String role) {
        User user = new User();
        user.setEmail("caller@example.test");
        when(jwtService.extractEmail(anyString())).thenReturn(user.getEmail());
        when(jwtService.extractRole(anyString())).thenReturn(role);
        when(jwtService.validateToken(anyString(), anyString())).thenReturn(true);
        when(userRepository.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
    }

    @Test
    void refusedWithoutALogin() throws Exception {
        for (String path : new String[]{SIGNUP, SYSTEM_USER}) {
            mvc.perform(create(path)).andExpect(status().is4xxClientError());
            mvc.perform(create(path + "/")).andExpect(status().is4xxClientError());
        }
        verifyNoInteractions(userService);
    }

    @Test
    void refusedForMerchantsAndFranchises() throws Exception {
        for (String role : new String[]{"MERCHANT", "FRANCHISE"}) {
            signedInAs(role);
            for (String path : new String[]{SIGNUP, SYSTEM_USER}) {
                mvc.perform(create(path).header("Authorization", "Bearer test")).andExpect(status().isForbidden());
            }
        }
        verifyNoInteractions(userService);
    }

    @Test
    void allowedForAdmins() throws Exception {
        User created = new User();
        created.setEmail("new@example.test");
        created.setRole("ADMIN");

        for (String role : new String[]{"ADMIN", "SUPER_ADMIN"}) {
            signedInAs(role);
            when(userService.signUpUser(any())).thenReturn(Optional.of(created));
            when(userService.createSystemUser(anyString(), anyString(), anyString())).thenReturn(created);
            for (String path : new String[]{SIGNUP, SYSTEM_USER}) {
                mvc.perform(create(path).header("Authorization", "Bearer test"))
                        .andExpect(status().is2xxSuccessful());
            }
        }
    }

    @Test
    void loginStaysOpen() throws Exception {
        when(userService.loginUser(any(), any())).thenReturn(
                new UserService.LoginResult(UserService.LoginStatus.INVALID_CREDENTIALS, null));

        mvc.perform(post("/users/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());

        Mockito.verify(userService).loginUser(any(), any());
    }
}
