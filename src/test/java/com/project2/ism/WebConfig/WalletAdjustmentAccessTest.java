package com.project2.ism.WebConfig;

import com.project2.ism.Controller.WalletAdjustmentController;
import com.project2.ism.Model.Users.Permission;
import com.project2.ism.Model.Users.User;
import com.project2.ism.Repository.UserRepository;
import com.project2.ism.Security.JwtAuthFilter;
import com.project2.ism.Service.WalletAdjustmentService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import com.project2.ism.Controller.PrefundWalletRequestController;
import com.project2.ism.Service.AdminServices.AdminPermissionCheck;
import com.project2.ism.Service.PrefundWalletRequestService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Who may put money into a wallet: /wallet-adjustment needs the SuperAdmin or an Admin with "Wallet Adjustment";
 * approving a prefund request needs "Prefund Authorization". Runs the real SecurityConfig and controllers.
 */
@SpringJUnitWebConfig(classes = {SecurityConfig.class, WalletAdjustmentAccessTest.Beans.class})
@TestPropertySource(properties = "app.cors.allowed-origin=http://localhost:5173")
class WalletAdjustmentAccessTest {

    @Configuration
    @EnableWebMvc
    static class Beans {
        /** The JWT filter is not under test: let every request through to the access rules. */
        @Bean
        JwtAuthFilter jwtAuthFilter() throws Exception {
            JwtAuthFilter filter = mock(JwtAuthFilter.class);
            doAnswer(i -> {
                ((FilterChain) i.getArgument(2)).doFilter(i.getArgument(0), i.getArgument(1));
                return null;
            }).when(filter).doFilter(any(ServletRequest.class), any(ServletResponse.class), any(FilterChain.class));
            return filter;
        }

        @Bean
        WalletAdjustmentService walletAdjustmentService() {
            return mock(WalletAdjustmentService.class);
        }

        @Bean
        UserRepository userRepository() {
            return mock(UserRepository.class);
        }

        @Bean
        WalletAdjustmentController walletAdjustmentController() {
            return new WalletAdjustmentController();
        }

        @Bean
        AdminPermissionCheck adminPermissionCheck(UserRepository users) {
            return new AdminPermissionCheck(users);
        }

        @Bean
        PrefundWalletRequestService prefundWalletRequestService() {
            return mock(PrefundWalletRequestService.class);
        }

        @Bean
        PrefundWalletRequestController prefundWalletRequestController(PrefundWalletRequestService service,
                                                                      AdminPermissionCheck permissions) {
            return new PrefundWalletRequestController(service, permissions);
        }
    }

    @Autowired
    WebApplicationContext wac;
    @Autowired
    WalletAdjustmentService wallets;
    @Autowired
    UserRepository users;
    @Autowired
    PrefundWalletRequestService prefunds;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(wac).apply(springSecurity()).build();
        reset(wallets, users, prefunds);
        account("admin-with@x.test", "Wallet Adjustment");
        account("admin-without@x.test", "Invoice Management");
        account("admin-prefund@x.test", "Prefund Authorization");
    }

    private void account(String email, String permission) {
        Permission p = mock(Permission.class);
        when(p.getName()).thenReturn(permission);
        User account = mock(User.class);
        when(account.getPermissions()).thenReturn(Set.of(p));
        when(users.findByEmail(email)).thenReturn(Optional.of(account));
    }

    private static List<MockHttpServletRequestBuilder> everyCall() {
        String body = "{\"customerId\":1,\"actionOnBalance\":\"CREDIT\",\"amount\":500,\"remark\":\"test\"}";
        return List.of(
                post("/wallet-adjustment/merchant").contentType(MediaType.APPLICATION_JSON).content(body),
                post("/wallet-adjustment/franchise").contentType(MediaType.APPLICATION_JSON).content(body),
                get("/wallet-adjustment/merchant/1"),
                get("/wallet-adjustment/franchise/1"));
    }

    private void everyCallAnswers(int expected, String email, String role) throws Exception {
        for (MockHttpServletRequestBuilder call : everyCall()) {
            if (role != null) {
                call = call.with(user(email).roles(role));
            }
            var result = mvc.perform(call).andReturn();
            assertEquals(expected, result.getResponse().getStatus(),
                    role + " " + result.getRequest().getMethod() + " " + result.getRequest().getRequestURI());
        }
    }

    @Test
    void merchantsFranchisesAndAnonymous_areRefused() throws Exception {
        everyCallAnswers(403, "m@x.test", "MERCHANT");
        everyCallAnswers(403, "f@x.test", "FRANCHISE");
        everyCallAnswers(403, null, null);
        // an account with the permission name but not an admin login is refused too
        everyCallAnswers(403, "admin-with@x.test", "MERCHANT");
        verifyNoInteractions(wallets);
    }

    @Test
    void anAdminWithoutThePermission_isRefused() throws Exception {
        everyCallAnswers(403, "admin-without@x.test", "ADMIN");
        everyCallAnswers(403, "unknown@x.test", "ADMIN");
        verifyNoInteractions(wallets);
    }

    @Test
    void anAdminWithThePermission_andTheSuperAdmin_work() throws Exception {
        everyCallAnswers(200, "admin-with@x.test", "ADMIN");
        everyCallAnswers(200, "boss@x.test", "SUPER_ADMIN");
        verify(wallets, times(2)).adjustMerchantWallet(eq(1L), eq("CREDIT"), any(), eq("test"));
        verify(wallets, times(2)).adjustFranchiseWallet(eq(1L), eq("CREDIT"), any(), eq("test"));
    }

    // ------------------------------------------------- prefund requests: approving one credits a wallet

    private static List<MockHttpServletRequestBuilder> adminPrefundCalls() {
        return List.of(
                put("/prefund/7/action").param("action", "APPROVED"),
                put("/prefund/7/action").param("action", "REJECTED"),
                get("/prefund").param("page", "0").param("size", "10"),
                get("/prefund/7"));
    }

    private int status(MockHttpServletRequestBuilder call, String email, String role) throws Exception {
        if (role != null) {
            call = call.with(user(email).roles(role));
        }
        return mvc.perform(call).andReturn().getResponse().getStatus();
    }

    @Test
    void aMerchantOrFranchise_cannotApproveOrReadPrefundRequests() throws Exception {
        for (String[] who : new String[][]{{"m@x.test", "MERCHANT"}, {"f@x.test", "FRANCHISE"}, {null, null},
                {"admin-without@x.test", "ADMIN"}, {"admin-with@x.test", "ADMIN"}}) {
            for (MockHttpServletRequestBuilder call : adminPrefundCalls()) {
                assertEquals(403, status(call, who[0], who[1]), "role " + who[1] + " " + who[0]);
            }
        }
        verifyNoInteractions(prefunds);
    }

    @Test
    void theAdminWithPrefundAuthorization_andTheSuperAdmin_canApprove() throws Exception {
        assertEquals(200, status(put("/prefund/7/action").param("action", "APPROVED"), "admin-prefund@x.test", "ADMIN"));
        assertEquals(200, status(put("/prefund/7/action").param("action", "APPROVED"), "boss@x.test", "SUPER_ADMIN"));
        verify(prefunds, times(2)).processPrefundAction(eq(7L), any());
    }

    @Test
    void merchantsAndFranchises_canStillRaiseARequest() throws Exception {
        // the body is incomplete, so the answer is a validation error; what matters is that it is not "forbidden"
        for (String role : new String[]{"MERCHANT", "FRANCHISE"}) {
            assertNotEquals(403, status(multipart("/prefund/request"), "x@x.test", role), role);
        }
    }
}
