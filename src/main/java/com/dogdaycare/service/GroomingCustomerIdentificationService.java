package com.dogdaycare.service;

import com.dogdaycare.dto.GroomingRequestForm;
import com.dogdaycare.model.EvaluationRequest;
import com.dogdaycare.model.GroomingClient;
import com.dogdaycare.model.User;
import com.dogdaycare.repository.EvaluationRepository;
import com.dogdaycare.repository.GroomingClientRepository;
import com.dogdaycare.repository.GroomingRequestRepository;
import com.dogdaycare.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Service
@Transactional(readOnly = true)
public class GroomingCustomerIdentificationService {

    private final UserRepository userRepository;
    private final EvaluationRepository evaluationRepository;
    private final GroomingClientRepository clientRepository;
    private final GroomingRequestRepository requestRepository;

    public GroomingCustomerIdentificationService(
            UserRepository userRepository,
            EvaluationRepository evaluationRepository,
            GroomingClientRepository clientRepository,
            GroomingRequestRepository requestRepository
    ) {
        this.userRepository = userRepository;
        this.evaluationRepository = evaluationRepository;
        this.clientRepository = clientRepository;
        this.requestRepository = requestRepository;
    }

    // --------------------------------------------------
    // Internal identification results
    // --------------------------------------------------

    public enum MatchType {

        AUTHENTICATED_DAYCARE,
        APPROVED_DAYCARE_CANDIDATE,
        RETURNING_GROOMING_CANDIDATE,
        NEW_GROOMING,
        AMBIGUOUS
    }

    public record CustomerMatch(
            MatchType type,
            Long userId,
            Long groomingClientId
    ) {
    }

    // --------------------------------------------------
    // Public customer identification
    // --------------------------------------------------

    public CustomerMatch identifyPublicCustomer(
            GroomingRequestForm form
    ) {

        validateIdentityFields(form);

        String email = normalize(form.getClientEmail());

        List<User> users =
                userRepository.findByNormalizedUsername(email);

        if (users.size() > 1) {
            return ambiguousMatch();
        }

        if (users.size() == 1) {

            User user = users.get(0);

            if (isActiveCustomer(user)
                    && matchesApprovedEvaluation(form)) {

                return resolveApprovedCustomer(
                        form,
                        user,
                        MatchType.APPROVED_DAYCARE_CANDIDATE
                );
            }
        }

        // No matching approved daycare account.
        // Check the existing grooming customer history.

        return identifyReturningGroomingCustomer(form);
    }

    // --------------------------------------------------
    // Authenticated daycare customer identification
    // --------------------------------------------------

    public CustomerMatch identifyAuthenticatedCustomer(
            String authenticatedUsername,
            GroomingRequestForm form
    ) {

        validateIdentityFields(form);

        if (normalize(authenticatedUsername).isEmpty()) {
            throw new IllegalArgumentException(
                    "An authenticated customer account is required."
            );
        }

        User user = userRepository
                .findByUsername(authenticatedUsername)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Customer account not found."
                        )
                );

        if (!isActiveCustomer(user)) {
            throw new IllegalArgumentException(
                    "An active customer account is required."
            );
        }

        if (!sameText(
                user.getUsername(),
                form.getClientEmail()
        )) {
            throw new IllegalArgumentException(
                    "Please use the email associated with your customer account."
            );
        }

        return resolveApprovedCustomer(
                form,
                user,
                MatchType.AUTHENTICATED_DAYCARE
        );
    }

    // --------------------------------------------------
    // Approved evaluation matching
    // --------------------------------------------------

    private boolean matchesApprovedEvaluation(
            GroomingRequestForm form
    ) {

        List<EvaluationRequest> evaluations =
                evaluationRepository.findApprovedByNormalizedEmail(
                        normalize(form.getClientEmail())
                );

        return evaluations.stream()
                .anyMatch(evaluation ->
                        sameText(
                                evaluation.getClientName(),
                                form.getClientName()
                        )
                                && matchesEvaluationDog(
                                evaluation,
                                form.getDogName()
                        )
                );
    }

    private boolean matchesEvaluationDog(
            EvaluationRequest evaluation,
            String dogName
    ) {

        // Check the primary dog.

        if (sameText(
                evaluation.getDogName(),
                dogName
        )) {
            return true;
        }

        // Check additional dogs.

        if (evaluation.getAdditionalDogs() == null) {
            return false;
        }

        return evaluation.getAdditionalDogs()
                .stream()
                .filter(dog -> dog != null)
                .anyMatch(dog ->
                        sameText(dog.getName(), dogName)
                );
    }

    // --------------------------------------------------
    // Resolve an approved daycare customer's
    // existing grooming profile
    // --------------------------------------------------

    private CustomerMatch resolveApprovedCustomer(
            GroomingRequestForm form,
            User user,
            MatchType matchType
    ) {

        Optional<GroomingClient> linkedClient =
                clientRepository.findByUserId(user.getId());

        // An existing account-linked grooming profile
        // takes precedence over name/email matching.

        if (linkedClient.isPresent()) {

            return new CustomerMatch(
                    matchType,
                    user.getId(),
                    linkedClient.get().getId()
            );
        }

        // The customer may have received grooming services
        // before becoming an approved daycare client.

        List<GroomingClient> matches =
                findMatchingGroomingClients(form);

        if (matches.size() > 1) {
            return ambiguousMatch();
        }

        if (matches.size() == 1) {

            GroomingClient client = matches.get(0);

            // Do not automatically reuse a grooming client
            // already linked to a different user.

            if (client.getUser() != null
                    && !user.getId().equals(
                    client.getUser().getId()
            )) {

                return ambiguousMatch();
            }

            return new CustomerMatch(
                    matchType,
                    user.getId(),
                    client.getId()
            );
        }

        // Approved daycare customer without a grooming profile.

        return new CustomerMatch(
                matchType,
                user.getId(),
                null
        );
    }

    // --------------------------------------------------
    // Returning grooming-only customer identification
    // --------------------------------------------------

    private CustomerMatch identifyReturningGroomingCustomer(
            GroomingRequestForm form
    ) {

        List<GroomingClient> matches =
                findMatchingGroomingClients(form);

        if (matches.isEmpty()) {

            return new CustomerMatch(
                    MatchType.NEW_GROOMING,
                    null,
                    null
            );
        }

        if (matches.size() > 1) {
            return ambiguousMatch();
        }

        GroomingClient client = matches.get(0);

        // Prevent conflicting account associations.

        if (client.getUser() != null
                && !sameText(
                client.getUser().getUsername(),
                form.getClientEmail()
        )) {

            return ambiguousMatch();
        }

        return new CustomerMatch(
                MatchType.RETURNING_GROOMING_CANDIDATE,
                null,
                client.getId()
        );
    }

    // --------------------------------------------------
    // Search existing grooming history
    // --------------------------------------------------

    private List<GroomingClient> findMatchingGroomingClients(
            GroomingRequestForm form
    ) {

        return clientRepository.findMatchingClients(
                        normalize(form.getClientEmail()),
                        normalize(form.getClientName())
                )
                .stream()
                .filter(client ->
                        requestRepository
                                .existsByGroomingClientIdAndDogNameIgnoreCase(
                                        client.getId(),
                                        form.getDogName().trim()
                                )
                )
                .toList();
    }

    // --------------------------------------------------
    // Helpers
    // --------------------------------------------------

    private boolean isActiveCustomer(User user) {

        return user != null
                && user.isEnabled()
                && "CUSTOMER".equalsIgnoreCase(user.getRole());
    }

    private boolean sameText(String first, String second) {

        String normalizedFirst = normalize(first);
        String normalizedSecond = normalize(second);

        return !normalizedFirst.isEmpty()
                && normalizedFirst.equals(normalizedSecond);
    }

    private String normalize(String value) {

        return value == null
                ? ""
                : value.trim().toLowerCase(Locale.ROOT);
    }

    private CustomerMatch ambiguousMatch() {

        return new CustomerMatch(
                MatchType.AMBIGUOUS,
                null,
                null
        );
    }

    private void validateIdentityFields(
            GroomingRequestForm form
    ) {

        if (form == null
                || normalize(form.getClientName()).isEmpty()
                || normalize(form.getClientEmail()).isEmpty()
                || normalize(form.getDogName()).isEmpty()) {

            throw new IllegalArgumentException(
                    "Customer name, email and dog name are required."
            );
        }
    }
}