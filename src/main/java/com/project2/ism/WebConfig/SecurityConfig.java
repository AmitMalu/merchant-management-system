

package com.project2.ism.WebConfig;

import com.project2.ism.Security.JwtAuthFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.cors.CorsConfigurationSource;

import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true)
public class SecurityConfig {

    private final JwtAuthFilter jwtAuthFilter;

    @Value("${app.cors.allowed-origin}")
    private String allowedOrigin;

    public SecurityConfig(JwtAuthFilter jwtAuthFilter) {
        this.jwtAuthFilter = jwtAuthFilter;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                // Remove securityMatchers - this was limiting the scope
                .authorizeHttpRequests(auth -> auth

                        .requestMatchers(
                                "/",
                                "/index.html",
                                "/assets/**",
                                "/favicon.ico",
                                "/error"
                        ).permitAll()

                        .requestMatchers("/users/admin/**").hasAnyRole("ADMIN", "SUPER_ADMIN")

                        // SMS on/off switches: admins only.
                        .requestMatchers("/sms-settings/**").hasAnyRole("ADMIN", "SUPER_ADMIN")

                        // These create an account with whatever role is asked for: admins only. They used
                        // to fall under /users/** below, open to anyone without a login.
                        .requestMatchers("/users/signup", "/users/create-system-user")
                        .hasAnyRole("ADMIN", "SUPER_ADMIN")

                        .requestMatchers("/users/**").permitAll()

                        .requestMatchers("/actuator/health").permitAll()

                        .requestMatchers("/razorpay/notification").permitAll()

                        .requestMatchers("/mosambee/notification").permitAll()

                        // Temporary Paytm notification receiver (log only for now).
                        .requestMatchers("/paytm/notification").permitAll()

                        // Admin-only: these were open to the internet. /payment-vimo/**
                        // triggers vendor master-data syncs, /update-transaction/** edits
                        // transactions, and /tools/encrypt/** encrypts any JSON with the
                        // payout vendor's key — left public, that last one lets anyone
                        // forge a valid-looking vendor callback.
                        .requestMatchers(
                                "/payment-vimo/**",
                                "/update-transaction/**",
                                "/tools/encrypt/**"
                        ).hasAnyRole("ADMIN", "SUPER_ADMIN")

                        // /vidual-pay/credit-card/** and /billpay/config/** used to be
                        // permitAll ("remove this later"); they now fall through to
                        // anyRequest().authenticated() — a valid login is required.

                        // Called by the payout vendor, not a logged-in user. Authenticity
                        // rests on the payload decrypting with the vendor key, and
                        // PayoutService refuses callbacks that conflict with a final status.
                        .requestMatchers("/payment-payout/callback").permitAll()

                        // Nixasoft's callback. It is unsigned, so it only triggers a status check with them.
                        .requestMatchers("/nixasoft/callback").permitAll()

                        .requestMatchers(
                                "/vendors/**",
                                "/vendor-rates/**"
                        ).hasAnyRole("ADMIN", "SUPER_ADMIN")

                        .requestMatchers("/products/**")
                        .hasAnyRole("ADMIN", "SUPER_ADMIN")

                        .requestMatchers("/monitoring/**")
                        .hasAnyRole("ADMIN", "SUPER_ADMIN")

                        // Team Roles: SuperAdmin, or an Admin with the "Team Roles" permission
                        // (the permission itself is checked in EmployeeCallerResolver).
                        .requestMatchers("/admin/employees", "/admin/employees/**",
                                "/admin/departments", "/admin/departments/**",
                                "/admin/shifts", "/admin/shifts/**")
                        .hasAnyRole("ADMIN", "SUPER_ADMIN")

                        // Chargebacks: the admin side needs ADMIN or SUPER_ADMIN here, and the "Chargeback Management" /
                        // "Chargeback Resolve" permission is checked again in ChargebackCallerResolver. The merchant side
                        // is only for a logged-in merchant; the merchant id always comes from the login, never the request.
                        .requestMatchers("/admin/chargebacks", "/admin/chargebacks/**")
                        .hasAnyRole("ADMIN", "SUPER_ADMIN")
                        .requestMatchers("/chargebacks/my", "/chargebacks/my/**")
                        .hasRole("MERCHANT")

                        // Credits or debits any merchant or franchise wallet: admins only. This used to fall through
                        // to "any logged-in user". The "Wallet Adjustment" permission is checked in the controller.
                        .requestMatchers("/wallet-adjustment", "/wallet-adjustment/**")
                        .hasAnyRole("ADMIN", "SUPER_ADMIN")

                        // Prefund requests: a merchant or franchise may only raise one. Reading them and approving one
                        // (which credits the wallet) are for admins; the permission is checked in the controller.
                        .requestMatchers("/prefund/request").authenticated()
                        .requestMatchers("/prefund", "/prefund/**")
                        .hasAnyRole("ADMIN", "SUPER_ADMIN")

                        // Invoices: admins only here; the "Invoice Management" permission is checked again in
                        // InvoiceCallerResolver.
                        .requestMatchers("/admin/invoices", "/admin/invoices/**")
                        .hasAnyRole("ADMIN", "SUPER_ADMIN")
                        // A merchant or franchise reads its own issued invoices (who they are comes from the login).
                        .requestMatchers("/invoices/my", "/invoices/my/**")
                        .hasAnyRole("MERCHANT", "FRANCHISE")

                        .requestMatchers("/franchise-wallet/**")
                        .hasRole("FRANCHISE")

                        // Admin dashboard logs (request / response data): admins only. These used to
                        // fall through to "any logged-in user".
                        .requestMatchers("/admin-logs/**")
                        .hasAnyRole("ADMIN", "SUPER_ADMIN")

                        // Reloading the Bill Avenue biller list changes what every merchant sees.
                        .requestMatchers("/billpay/config/sync-billers").hasAnyRole("ADMIN", "SUPER_ADMIN")

                        // A merchant or franchise may ask which products it has a routing for (for its menu).
                        .requestMatchers("/payment-routing/my-products", "/payment-routing/my-menu").authenticated()

                        // Payment configuration: vendor credentials, vendors, charges, modes, products and
                        // routing. Admin / super admin only. These used to fall through to "any logged-in
                        // user", so a merchant or franchise could read and change vendor credentials and
                        // charges. (Payouts themselves use /payment-payout/**, which is not affected.)
                        .requestMatchers(
                                "/payment-vendor-credentials", "/payment-vendor-credentials/**",
                                "/payment-vendors", "/payment-vendors/**",
                                "/payment-charges", "/payment-charges/**",
                                "/payment-modes", "/payment-modes/**",
                                "/payment-products", "/payment-products/**",
                                "/payment-vendor-routing", "/payment-vendor-routing/**",
                                "/payment-routing", "/payment-routing/**"
                        ).hasAnyRole("ADMIN", "SUPER_ADMIN")

                        // Credit card bill payment: merchants and franchises (and only if admin has
                        // switched it on for the account, checked in the service).
                        .requestMatchers("/credit-card/**")
                        .hasAnyRole("MERCHANT", "FRANCHISE")

                        // Credit card bill payment report: every role sees only its own scope
                        // (decided in CreditCardReportService from the logged-in user).
                        .requestMatchers("/reports/credit-card/**", "/reports/credit-card")
                        .hasAnyRole("ADMIN", "SUPER_ADMIN", "MERCHANT", "FRANCHISE")

                        // Admin > Other > Notification URL: where payment notifications are forwarded.
                        .requestMatchers("/notification-callbacks/**", "/notification-callbacks")
                        .hasAnyRole("ADMIN", "SUPER_ADMIN")

                        // Payout report for franchises (its own payouts + its merchants').
                        .requestMatchers("/reports/payout/franchise/**", "/reports/payout/franchise")
                        .hasRole("FRANCHISE")

                        // The Payout / Credit card switches and the lien amount decide who may move
                        // money, so only admins may read or change them. These used to fall through
                        // to "any logged-in user".
                        .requestMatchers("/merchants/*/settings", "/franchise/*/settings")
                        .hasAnyRole("ADMIN", "SUPER_ADMIN")

                        // Admin dashboard: today's Payout and Bill payment numbers.
                        .requestMatchers("/admin-dashboard/payments-today")
                        .hasAnyRole("ADMIN", "SUPER_ADMIN")

                        .anyRequest().authenticated()
                )
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )
                .csrf(csrf -> csrf.disable())
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowCredentials(true);

        // Use environment-specific origins in production
        config.setAllowedOrigins(List.of(
                "http://localhost:5173",
                "http://localhost:5175",
                "http://103.93.97.204:5173",
                "https://portal.ashwamlearning.co.in:5173",
                "https://portal.utsabpay.com",
                allowedOrigin
        ));
//        config.addAllowedOriginPattern("*");

        config.setAllowedHeaders(List.of(
                "Authorization",
                "Content-Type",
                "Accept",
                "Origin",
                "Access-Control-Request-Method",
                "Access-Control-Request-Headers"
        ));

        config.setAllowedMethods(List.of(
                "GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"
        ));

        config.setExposedHeaders(List.of(
                "Authorization",
                "Content-Disposition"
        ));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}