package com.dogdaycare.it;

import com.dogdaycare.model.User;
import com.dogdaycare.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ActiveProfiles("test")
class GroomingSecurityIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private static final String PASSWORD = "GroomingTest123!";

    @BeforeEach
    void setup() {

        createUser("security-groomer@test.local", "GROOMER", true);
        createUser("security-admin@test.local", "ADMIN", true);
        createUser("security-customer@test.local", "CUSTOMER", true);
        createUser("security-employee@test.local", "EMPLOYEE", true);
        createUser("disabled-groomer@test.local", "GROOMER", false);
    }

    private void createUser(String email,
                            String role,
                            boolean enabled) {

        User user = new User();

        user.setUsername(email);
        user.setFullName("Security Test " + role);
        user.setPassword(passwordEncoder.encode(PASSWORD));
        user.setRole(role);
        user.setEnabled(enabled);

        userRepository.save(user);
    }

    // ==========================================
    // Public access
    // ==========================================

    @Test
    void publicGroomingPageDoesNotRequireLogin() throws Exception {

        mvc.perform(get("/grooming"))
                .andExpect(status().isOk())
                .andExpect(view().name("grooming"));
    }

    @Test
    void anonymousCannotAccessProtectedGroomingPages() throws Exception {

        mvc.perform(get("/groomer"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/login"));

        mvc.perform(get("/booking/grooming"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/login"));
    }

    // ==========================================
    // Dashboard authorization
    // ==========================================

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminCanAccessGroomerDashboard() throws Exception {

        mvc.perform(get("/groomer"))
                .andExpect(status().isOk())
                .andExpect(view().name("groomer"));
    }

    @Test
    @WithMockUser(roles = "GROOMER")
    void groomerCanAccessGroomerDashboard() throws Exception {

        mvc.perform(get("/groomer"))
                .andExpect(status().isOk())
                .andExpect(view().name("groomer"));
    }

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerCannotAccessGroomerDashboard() throws Exception {

        mvc.perform(get("/groomer"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "EMPLOYEE")
    void employeeCannotAccessGroomerDashboard() throws Exception {

        mvc.perform(get("/groomer"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerCanAccessCustomerGroomingPage() throws Exception {

        mvc.perform(get("/booking/grooming"))
                .andExpect(status().isOk())
                .andExpect(view().name("customer-grooming"));
    }

    @Test
    @WithMockUser(roles = "GROOMER")
    void groomerCannotAccessOtherRoleDashboards() throws Exception {

        mvc.perform(get("/admin"))
                .andExpect(status().isForbidden());

        mvc.perform(get("/employee"))
                .andExpect(status().isForbidden());

        mvc.perform(get("/booking"))
                .andExpect(status().isForbidden());

        mvc.perform(get("/booking/grooming"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "EMPLOYEE")
    void employeeCannotAccessCustomerGroomingPage() throws Exception {

        mvc.perform(get("/booking/grooming"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminCannotAccessCustomerGroomingPage() throws Exception {

        mvc.perform(get("/booking/grooming"))
                .andExpect(status().isForbidden());
    }

    // ==========================================
    // Login redirects
    // ==========================================

    @Test
    void groomerLoginRedirectsToGroomerDashboard() throws Exception {

        verifyLoginRedirect(
                "security-groomer@test.local",
                "/groomer"
        );
    }

    @Test
    void adminLoginStillRedirectsToAdminDashboard() throws Exception {

        verifyLoginRedirect(
                "security-admin@test.local",
                "/admin"
        );
    }

    @Test
    void customerLoginStillRedirectsToBookingDashboard() throws Exception {

        verifyLoginRedirect(
                "security-customer@test.local",
                "/booking"
        );
    }

    @Test
    void employeeLoginStillRedirectsToEmployeeDashboard() throws Exception {

        verifyLoginRedirect(
                "security-employee@test.local",
                "/employee"
        );
    }

    @Test
    void disabledGroomerCannotLogIn() throws Exception {

        mvc.perform(post("/login")
                        .with(csrf())
                        .param("username", "disabled-groomer@test.local")
                        .param("password", PASSWORD))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?error=true"));
    }

    @Test
    @WithMockUser(roles = "GROOMER")
    void groomerHomeRedirectsToGroomerDashboard() throws Exception {

        mvc.perform(get("/"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/groomer"));
    }

    private void verifyLoginRedirect(String username,
                                     String destination) throws Exception {

        mvc.perform(post("/login")
                        .with(csrf())
                        .param("username", username)
                        .param("password", PASSWORD))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(destination));
    }
}