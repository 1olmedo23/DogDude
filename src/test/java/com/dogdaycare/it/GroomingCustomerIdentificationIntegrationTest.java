package com.dogdaycare.it;

import com.dogdaycare.dto.GroomingRequestForm;
import com.dogdaycare.model.*;
import com.dogdaycare.repository.*;
import com.dogdaycare.service.GroomingCustomerIdentificationService;
import com.dogdaycare.service.GroomingCustomerIdentificationService.CustomerMatch;
import com.dogdaycare.service.GroomingCustomerIdentificationService.MatchType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@ActiveProfiles("test")
@Import(GroomingCustomerIdentificationService.class)
class GroomingCustomerIdentificationIntegrationTest {

    @Autowired
    private GroomingCustomerIdentificationService service;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EvaluationRepository evaluationRepository;

    @Autowired
    private GroomingClientRepository clientRepository;

    @Autowired
    private GroomingRequestRepository requestRepository;

    @Autowired
    private TestEntityManager entityManager;

    // --------------------------------------------------
    // TEST 1: Approved daycare customer, primary dog
    // --------------------------------------------------

    @Test
    void matchesApprovedDaycareCustomerAndPrimaryDog() {

        User user = createUser(
                "jane@test.local",
                "CUSTOMER",
                true
        );

        createEvaluation(
                "Jane Smith",
                "jane@test.local",
                "Buddy",
                true,
                List.of()
        );

        flushAndClear();

        CustomerMatch match = service.identifyPublicCustomer(
                form(
                        " jane smith ",
                        " JANE@TEST.LOCAL ",
                        " BUDDY "
                )
        );

        assertThat(match.type())
                .isEqualTo(MatchType.APPROVED_DAYCARE_CANDIDATE);

        assertThat(match.userId())
                .isEqualTo(user.getId());

        assertThat(match.groomingClientId())
                .isNull();
    }

    // --------------------------------------------------
    // TEST 2: Additional dog and linked grooming profile
    // --------------------------------------------------

    @Test
    void matchesAdditionalDogAndExistingLinkedProfile() {

        User user = createUser(
                "multiple@test.local",
                "CUSTOMER",
                true
        );

        createEvaluation(
                "Jane Smith",
                "multiple@test.local",
                "Buddy",
                true,
                List.of(
                        new EvaluationRequest.AdditionalDog(
                                "Max",
                                "Poodle"
                        )
                )
        );

        GroomingClient client = createClient(
                "Jane Smith",
                "multiple@test.local",
                user
        );

        flushAndClear();

        CustomerMatch match = service.identifyPublicCustomer(
                form(
                        "Jane Smith",
                        "multiple@test.local",
                        "MAX"
                )
        );

        assertThat(match.type())
                .isEqualTo(MatchType.APPROVED_DAYCARE_CANDIDATE);

        assertThat(match.userId())
                .isEqualTo(user.getId());

        assertThat(match.groomingClientId())
                .isEqualTo(client.getId());
    }

    // --------------------------------------------------
    // TEST 3: Disabled accounts, unapproved evaluations
    // and staff accounts do not qualify
    // --------------------------------------------------

    @Test
    void excludesAccountsThatDoNotQualifyAsApprovedCustomers() {

        createUser(
                "disabled@test.local",
                "CUSTOMER",
                false
        );

        createEvaluation(
                "Disabled Customer",
                "disabled@test.local",
                "Buddy",
                true,
                List.of()
        );

        createUser(
                "pending@test.local",
                "CUSTOMER",
                true
        );

        createEvaluation(
                "Pending Customer",
                "pending@test.local",
                "Buddy",
                false,
                List.of()
        );

        createUser(
                "staff@test.local",
                "EMPLOYEE",
                true
        );

        createEvaluation(
                "Staff Member",
                "staff@test.local",
                "Buddy",
                true,
                List.of()
        );

        flushAndClear();

        assertThat(service.identifyPublicCustomer(
                form(
                        "Disabled Customer",
                        "disabled@test.local",
                        "Buddy"
                )
        ).type()).isEqualTo(MatchType.NEW_GROOMING);

        assertThat(service.identifyPublicCustomer(
                form(
                        "Pending Customer",
                        "pending@test.local",
                        "Buddy"
                )
        ).type()).isEqualTo(MatchType.NEW_GROOMING);

        assertThat(service.identifyPublicCustomer(
                form(
                        "Staff Member",
                        "staff@test.local",
                        "Buddy"
                )
        ).type()).isEqualTo(MatchType.NEW_GROOMING);
    }

    // --------------------------------------------------
    // TEST 4: Incorrect identity details
    // --------------------------------------------------

    @Test
    void doesNotMatchIncorrectClientOrDogName() {

        createUser(
                "identity@test.local",
                "CUSTOMER",
                true
        );

        createEvaluation(
                "Jane Smith",
                "identity@test.local",
                "Buddy",
                true,
                List.of()
        );

        flushAndClear();

        assertThat(service.identifyPublicCustomer(
                form(
                        "Jane Smith",
                        "identity@test.local",
                        "Unknown Dog"
                )
        ).type()).isEqualTo(MatchType.NEW_GROOMING);

        assertThat(service.identifyPublicCustomer(
                form(
                        "Unknown Customer",
                        "identity@test.local",
                        "Buddy"
                )
        ).type()).isEqualTo(MatchType.NEW_GROOMING);
    }

    // --------------------------------------------------
    // TEST 5: Returning grooming-only customer
    // --------------------------------------------------

    @Test
    void matchesReturningGroomingOnlyCustomer() {

        GroomingClient client = createClient(
                "Returning Customer",
                "returning@test.local",
                null
        );

        createGroomingRequest(client, "Max");

        flushAndClear();

        CustomerMatch match = service.identifyPublicCustomer(
                form(
                        " returning customer ",
                        "RETURNING@TEST.LOCAL",
                        " max "
                )
        );

        assertThat(match.type())
                .isEqualTo(MatchType.RETURNING_GROOMING_CANDIDATE);

        assertThat(match.groomingClientId())
                .isEqualTo(client.getId());

        assertThat(match.userId())
                .isNull();
    }

    // --------------------------------------------------
    // TEST 6: Ambiguous grooming profiles
    // --------------------------------------------------

    @Test
    void doesNotArbitrarilySelectDuplicateGroomingProfiles() {

        GroomingClient first = createClient(
                "Jane Smith",
                "duplicate@test.local",
                null
        );

        GroomingClient second = createClient(
                "JANE SMITH",
                "DUPLICATE@TEST.LOCAL",
                null
        );

        createGroomingRequest(first, "Buddy");
        createGroomingRequest(second, "Buddy");

        flushAndClear();

        CustomerMatch match = service.identifyPublicCustomer(
                form(
                        "Jane Smith",
                        "duplicate@test.local",
                        "Buddy"
                )
        );

        assertThat(match.type())
                .isEqualTo(MatchType.AMBIGUOUS);

        assertThat(match.userId()).isNull();
        assertThat(match.groomingClientId()).isNull();
    }

    // --------------------------------------------------
    // TEST 7: Authenticated customer with a new dog
    // --------------------------------------------------

    @Test
    void recognizesAuthenticatedCustomerWithoutHistoricalDogMatch() {

        User user = createUser(
                "authenticated@test.local",
                "CUSTOMER",
                true
        );

        GroomingClient client = createClient(
                "Jane Smith",
                "authenticated@test.local",
                user
        );

        flushAndClear();

        CustomerMatch match =
                service.identifyAuthenticatedCustomer(
                        "authenticated@test.local",
                        form(
                                "Jane Smith",
                                "authenticated@test.local",
                                "New Dog"
                        )
                );

        assertThat(match.type())
                .isEqualTo(MatchType.AUTHENTICATED_DAYCARE);

        assertThat(match.userId())
                .isEqualTo(user.getId());

        assertThat(match.groomingClientId())
                .isEqualTo(client.getId());
    }

    // --------------------------------------------------
    // TEST 8: Authenticated customer submitting
    // a different account's email
    // --------------------------------------------------

    @Test
    void rejectsMismatchedAuthenticatedEmail() {

        createUser(
                "authenticated@test.local",
                "CUSTOMER",
                true
        );

        flushAndClear();

        assertThatThrownBy(() ->
                service.identifyAuthenticatedCustomer(
                        "authenticated@test.local",
                        form(
                                "Different Customer",
                                "different@test.local",
                                "Buddy"
                        )
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(
                        "email associated with your customer account"
                );
    }

    // --------------------------------------------------
    // TEST 9: Grooming-only customer later becomes
    // an approved daycare customer
    // --------------------------------------------------

    @Test
    void findsExistingGroomingProfileForNewlyApprovedDaycareCustomer() {

        GroomingClient client = createClient(
                "Jane Smith",
                "new-daycare@test.local",
                null
        );

        createGroomingRequest(client, "Buddy");

        User user = createUser(
                "new-daycare@test.local",
                "CUSTOMER",
                true
        );

        createEvaluation(
                "Jane Smith",
                "new-daycare@test.local",
                "Buddy",
                true,
                List.of()
        );

        flushAndClear();

        CustomerMatch match =
                service.identifyAuthenticatedCustomer(
                        "new-daycare@test.local",
                        form(
                                "Jane Smith",
                                "new-daycare@test.local",
                                "Buddy"
                        )
                );

        assertThat(match.type())
                .isEqualTo(MatchType.AUTHENTICATED_DAYCARE);

        assertThat(match.userId())
                .isEqualTo(user.getId());

        assertThat(match.groomingClientId())
                .isEqualTo(client.getId());

        // Identification must not modify the existing profile.

        GroomingClient savedClient = clientRepository
                .findById(client.getId())
                .orElseThrow();

        assertThat(savedClient.getUser())
                .isNull();
    }

    // --------------------------------------------------
    // Helpers
    // --------------------------------------------------

    private User createUser(
            String email,
            String role,
            boolean enabled
    ) {

        User user = new User();

        user.setUsername(email);
        user.setPassword("{noop}test-password");
        user.setRole(role);
        user.setEnabled(enabled);

        return userRepository.save(user);
    }

    private EvaluationRequest createEvaluation(
            String clientName,
            String email,
            String dogName,
            boolean approved,
            List<EvaluationRequest.AdditionalDog> additionalDogs
    ) {

        EvaluationRequest evaluation =
                new EvaluationRequest();

        evaluation.setClientName(clientName);
        evaluation.setEmail(email);
        evaluation.setPhone("2065551234");
        evaluation.setDogName(dogName);
        evaluation.setDogBreed("Poodle");
        evaluation.setApproved(approved);
        evaluation.setAdditionalDogs(additionalDogs);

        evaluation.setCreatedAt(
                LocalDateTime.of(
                        2026, 12, 20, 10, 0
                )
        );

        return evaluationRepository.save(evaluation);
    }

    private GroomingClient createClient(
            String name,
            String email,
            User user
    ) {

        GroomingClient client = new GroomingClient();

        client.setFullName(name);
        client.setEmail(email);
        client.setPhone("2065551234");
        client.setUser(user);

        return clientRepository.save(client);
    }

    private void createGroomingRequest(
            GroomingClient client,
            String dogName
    ) {

        GroomingRequest request = new GroomingRequest();

        request.setGroomingClient(client);
        request.setClientName(client.getFullName());
        request.setClientEmail(client.getEmail());
        request.setClientPhone(client.getPhone());
        request.setDogName(dogName);

        request.setWeightRange(
                GroomingWeightRange.LBS_75_100
        );

        request.setCoatType(
                GroomingCoatType.FLUFFY_LONG
        );

        request.setStatus(
                GroomingRequestStatus.PENDING
        );

        requestRepository.save(request);
    }

    private GroomingRequestForm form(
            String name,
            String email,
            String dogName
    ) {

        GroomingRequestForm form =
                new GroomingRequestForm();

        form.setClientName(name);
        form.setClientEmail(email);
        form.setClientPhone("2065551234");
        form.setDogName(dogName);

        return form;
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }
}