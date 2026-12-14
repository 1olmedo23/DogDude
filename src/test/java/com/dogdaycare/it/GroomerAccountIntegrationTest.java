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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ActiveProfiles("test")
class GroomerAccountIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private static final String ORIGINAL_PASSWORD = "OriginalTest123!";
    private static final String NEW_PASSWORD = "UpdatedTest123!";

    private static final String REDIRECT =
            "/admin#groomerAccountsSection";

    private User groomer;
    private User customer;

    @BeforeEach
    void setup() {

        groomer = createUser(
                "existing-groomer@test.local",
                "Existing Groomer",
                "GROOMER"
        );

        customer = createUser(
                "existing-customer@test.local",
                "Existing Customer",
                "CUSTOMER"
        );
    }

    private User createUser(String email,
                            String fullName,
                            String role) {

        User user = new User();

        user.setUsername(email);
        user.setFullName(fullName);
        user.setPassword(
                passwordEncoder.encode(ORIGINAL_PASSWORD)
        );
        user.setRole(role);
        user.setEnabled(true);

        return userRepository.save(user);
    }

    // ==========================================
    // Account creation
    // ==========================================

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminCanCreateGroomerAccount() throws Exception {

        mvc.perform(post("/admin/create-groomer")
                        .with(csrf())
                        .param("fullName", "  New Groomer  ")
                        .param("email", " NEW-GROOMER@test.local ")
                        .param("password", NEW_PASSWORD))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(REDIRECT))
                .andExpect(flash().attributeExists("groomerSuccess"));

        User saved = userRepository
                .findByUsername("new-groomer@test.local")
                .orElseThrow();

        assertThat(saved.getFullName()).isEqualTo("New Groomer");
        assertThat(saved.getRole()).isEqualTo("GROOMER");
        assertThat(saved.isEnabled()).isTrue();

        assertThat(saved.getPassword())
                .isNotEqualTo(NEW_PASSWORD);

        assertThat(passwordEncoder.matches(
                NEW_PASSWORD, saved.getPassword()
        )).isTrue();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void duplicateEmailIsRejected() throws Exception {

        long countBefore = userRepository.count();

        mvc.perform(post("/admin/create-groomer")
                        .with(csrf())
                        .param("fullName", "Duplicate Groomer")
                        .param("email", "EXISTING-CUSTOMER@test.local")
                        .param("password", NEW_PASSWORD))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(REDIRECT))
                .andExpect(flash().attributeExists("groomerError"));

        assertThat(userRepository.count())
                .isEqualTo(countBefore);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void invalidEmailIsRejected() throws Exception {

        mvc.perform(post("/admin/create-groomer")
                        .with(csrf())
                        .param("fullName", "Invalid Email Groomer")
                        .param("email", "invalid-email")
                        .param("password", NEW_PASSWORD))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("groomerError"));

        assertThat(userRepository.findByUsername("invalid-email"))
                .isEmpty();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void blankNameIsRejected() throws Exception {

        mvc.perform(post("/admin/create-groomer")
                        .with(csrf())
                        .param("fullName", "   ")
                        .param("email", "blank-name@test.local")
                        .param("password", NEW_PASSWORD))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("groomerError"));

        assertThat(userRepository.findByUsername("blank-name@test.local"))
                .isEmpty();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void oversizedPasswordIsRejected() throws Exception {

        mvc.perform(post("/admin/create-groomer")
                        .with(csrf())
                        .param("fullName", "Password Test")
                        .param("email", "long-password@test.local")
                        .param("password", "a".repeat(73)))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("groomerError"));

        assertThat(userRepository.findByUsername(
                "long-password@test.local"
        )).isEmpty();
    }

    // ==========================================
    // Account modifications
    // ==========================================

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminCanUpdateGroomerName() throws Exception {

        mvc.perform(post("/admin/groomers/{id}/name", groomer.getId())
                        .with(csrf())
                        .param("fullName", "Updated Groomer"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(REDIRECT))
                .andExpect(flash().attributeExists("groomerSuccess"));

        User saved = userRepository
                .findById(groomer.getId())
                .orElseThrow();

        assertThat(saved.getFullName())
                .isEqualTo("Updated Groomer");
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminCanChangeGroomerPassword() throws Exception {

        mvc.perform(post("/admin/groomers/{id}/password", groomer.getId())
                        .with(csrf())
                        .param("password", NEW_PASSWORD))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("groomerSuccess"));

        User saved = userRepository
                .findById(groomer.getId())
                .orElseThrow();

        assertThat(passwordEncoder.matches(
                NEW_PASSWORD, saved.getPassword()
        )).isTrue();

        assertThat(passwordEncoder.matches(
                ORIGINAL_PASSWORD, saved.getPassword()
        )).isFalse();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminCanDisableAndEnableGroomer() throws Exception {

        mvc.perform(post("/admin/groomers/{id}/toggle", groomer.getId())
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("groomerSuccess"));

        assertThat(userRepository.findById(groomer.getId())
                .orElseThrow().isEnabled()).isFalse();

        mvc.perform(post("/admin/groomers/{id}/toggle", groomer.getId())
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("groomerSuccess"));

        assertThat(userRepository.findById(groomer.getId())
                .orElseThrow().isEnabled()).isTrue();
    }

    // ==========================================
    // Cross-role protection
    // ==========================================

    @Test
    @WithMockUser(roles = "ADMIN")
    void groomerEndpointsCannotModifyCustomerAccount() throws Exception {

        mvc.perform(post("/admin/groomers/{id}/name", customer.getId())
                        .with(csrf())
                        .param("fullName", "Unauthorized Name"))
                .andExpect(flash().attributeExists("groomerError"));

        mvc.perform(post("/admin/groomers/{id}/password", customer.getId())
                        .with(csrf())
                        .param("password", NEW_PASSWORD))
                .andExpect(flash().attributeExists("groomerError"));

        mvc.perform(post("/admin/groomers/{id}/toggle", customer.getId())
                        .with(csrf()))
                .andExpect(flash().attributeExists("groomerError"));

        User unchanged = userRepository
                .findById(customer.getId())
                .orElseThrow();

        assertThat(unchanged.getFullName())
                .isEqualTo("Existing Customer");

        assertThat(unchanged.isEnabled()).isTrue();

        assertThat(passwordEncoder.matches(
                ORIGINAL_PASSWORD, unchanged.getPassword()
        )).isTrue();
    }

    @Test
    @WithMockUser(roles = "GROOMER")
    void groomerCannotManageGroomerAccounts() throws Exception {

        mvc.perform(post("/admin/create-groomer")
                        .with(csrf())
                        .param("fullName", "Unauthorized Groomer")
                        .param("email", "unauthorized@test.local")
                        .param("password", NEW_PASSWORD))
                .andExpect(status().isForbidden());

        mvc.perform(post("/admin/groomers/{id}/name", groomer.getId())
                        .with(csrf())
                        .param("fullName", "Unauthorized Name"))
                .andExpect(status().isForbidden());

        mvc.perform(post("/admin/groomers/{id}/password", groomer.getId())
                        .with(csrf())
                        .param("password", NEW_PASSWORD))
                .andExpect(status().isForbidden());

        mvc.perform(post("/admin/groomers/{id}/toggle", groomer.getId())
                        .with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerCannotCreateGroomerAccount() throws Exception {

        mvc.perform(post("/admin/create-groomer")
                        .with(csrf())
                        .param("fullName", "Unauthorized Groomer")
                        .param("email", "unauthorized@test.local")
                        .param("password", NEW_PASSWORD))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "EMPLOYEE")
    void employeeCannotCreateGroomerAccount() throws Exception {

        mvc.perform(post("/admin/create-groomer")
                        .with(csrf())
                        .param("fullName", "Unauthorized Groomer")
                        .param("email", "unauthorized@test.local")
                        .param("password", NEW_PASSWORD))
                .andExpect(status().isForbidden());
    }

    // ==========================================
    // CSRF protection
    // ==========================================

    @Test
    @WithMockUser(roles = "ADMIN")
    void accountCreationRequiresCsrfToken() throws Exception {

        mvc.perform(post("/admin/create-groomer")
                        .param("fullName", "CSRF Test")
                        .param("email", "csrf-test@test.local")
                        .param("password", NEW_PASSWORD))
                .andExpect(status().isForbidden());

        assertThat(userRepository.findByUsername("csrf-test@test.local"))
                .isEmpty();
    }
}