package com.project2.ism.WebConfig;

import com.project2.ism.Interceptor.RequestLoggingInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Autowired
    private RequestLoggingInterceptor requestLoggingInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(requestLoggingInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns(
                        "/actuator/**",
                        "/health/**",
                        "/swagger-ui/**",
                        "/v3/api-docs/**",
                        "/swagger-resources/**",
                        "/webjars/**",
                        "/static/**",
                        "/css/**",
                        "/js/**",
                        "/images/**",
                        "/razorpay/notification",
                        "/mosambee/notification",
                        "/paytm/notification",
                        "/payment-vimo/**",
                        "/vidual-pay/credit-card/**",
                        "/update-transaction/**",    //remove this later
                        "/admin/logs",
                        "/admin-logs",
                        "/payment-payout/callback",
                        "/nixasoft/callback"
                );
    }
}