package gr.aueb.cf.galaxis.security;

import gr.aueb.cf.galaxis.authentication.GitHubUserService;
import gr.aueb.cf.galaxis.authentication.NoProviderTokens;
import gr.aueb.cf.galaxis.authentication.OAuthProviders;
import gr.aueb.cf.galaxis.authentication.OAuthRedirects;
import jakarta.servlet.DispatcherType;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

import static org.springframework.security.config.http.SessionCreationPolicy.STATELESS;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfiguration {
    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final CustomAuthenticationEntryPoint authenticationEntryPoint;
    private final CustomAccessDeniedHandler accessDeniedHandler;

    @Value("${app.frontend-url}")
    private String frontendUrl;

    @Value("${app.cors.allowed-origins}")
    private List<String> allowedOrigins;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, OAuthProviders providers,
                                                   GitHubUserService gitHubUsers, OAuthRedirects oauthRedirects)
            throws Exception {
        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(req -> req
                        // Η δεύτερη αποστολή ενός stream (SSE) έχει ήδη περάσει τον έλεγχο στην πρώτη.
                        .dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/register/code",
                                "/api/auth/register/employer", "/api/auth/register/employer/code", "/api/auth/login",
                                "/api/auth/verifications/*", "/api/auth/password-reset",
                                "/api/auth/password-reset/code", "/api/auth/oauth/ticket").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/providers", OAuthProviders.AUTHORIZATION_BASE + "/*",
                                OAuthProviders.CALLBACK_BASE + "/*").permitAll()
                        .requestMatchers("/api/code-lists", "/api/code-lists/*/values", "/api/code-lists/*/values/**",
                                "/api/code-lists/*/order").hasRole("ADMIN")
                        .requestMatchers("/api/salary/years", "/api/salary/years/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/categories", "/api/companies", "/api/companies/*",
                                "/api/code-lists/*", "/api/images/*", "/api/salary/rates", "/api/salary/calculate",
                                "/api/salary/net")
                                .permitAll()
                        .requestMatchers("/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**").permitAll()
                        .requestMatchers("/api/users/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/categories", "/api/companies").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/jobs", "/api/jobs/*/publish").hasRole("RECRUITER")
                        .requestMatchers(HttpMethod.PUT, "/api/jobs/*").hasRole("RECRUITER")
                        .requestMatchers(HttpMethod.DELETE, "/api/jobs/*").hasRole("RECRUITER")
                        .requestMatchers(HttpMethod.POST, "/api/jobs/*/close").hasAnyRole("RECRUITER", "ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/jobs/*/applications").hasRole("CANDIDATE")
                        .requestMatchers("/api/account/cv").hasRole("CANDIDATE")
                        .requestMatchers(HttpMethod.GET, "/api/jobs/*/applications", "/api/jobs/*/stats")
                                .hasRole("RECRUITER")
                        .requestMatchers(HttpMethod.GET, "/api/applications/mine").hasRole("CANDIDATE")
                        .requestMatchers(HttpMethod.POST, "/api/applications/*/screen", "/api/applications/*/interviews",
                                "/api/applications/*/offer", "/api/applications/*/reject").hasRole("RECRUITER")
                        .requestMatchers(HttpMethod.POST, "/api/applications/*/withdraw",
                                "/api/applications/*/accept-offer", "/api/applications/*/decline-offer")
                                .hasRole("CANDIDATE")
                        // Ο ADMIN δεν βλέπει αιτήσεις ούτε βιογραφικά.
                        .requestMatchers("/api/applications/**").hasAnyRole("CANDIDATE", "RECRUITER")
                        // Συνομιλίες: τις ξεκινά μόνο ο recruiter· ο admin δεν τις βλέπει.
                        .requestMatchers(HttpMethod.POST, "/api/conversations").hasRole("RECRUITER")
                        .requestMatchers("/api/conversations/**").hasAnyRole("CANDIDATE", "RECRUITER")
                        // Ειδοποιήσεις: για αιτήσεις και αγγελίες, άρα μόνο υποψήφιοι και recruiters (V33).
                        .requestMatchers("/api/notifications", "/api/notifications/**").hasAnyRole("CANDIDATE", "RECRUITER")
                        .anyRequest().authenticated()
                )
                .sessionManagement(session -> session.sessionCreationPolicy(STATELESS))
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler));
        // Google / GitHub, μόνο όσοι έχουν client id και secret στο .env (docs/02 §23).
        if (!providers.registrations().isEmpty()) {
            http.oauth2Login(oauth -> oauth
                    .clientRegistrationRepository(new InMemoryClientRegistrationRepository(providers.registrations()))
                    .authorizedClientRepository(new NoProviderTokens())
                    .authorizationEndpoint(endpoint -> endpoint.baseUri(OAuthProviders.AUTHORIZATION_BASE))
                    .redirectionEndpoint(endpoint -> endpoint.baseUri(OAuthProviders.CALLBACK_BASE + "/*"))
                    .userInfoEndpoint(info -> info.userService(gitHubUsers))
                    // καμία σελίδα login στο backend: η οθόνη είναι του frontend
                    .loginPage(frontendUrl + "/login")
                    .successHandler(oauthRedirects)
                    .failureHandler(oauthRedirects));
        }
        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(allowedOrigins);
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type"));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }
}
