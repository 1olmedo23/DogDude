package com.dogdaycare.it;

import com.dogdaycare.model.GroomingAddOn;
import com.dogdaycare.model.GroomingPriceRange;
import com.dogdaycare.model.GroomingRequest;

import com.dogdaycare.service.EmailService;
import com.dogdaycare.service.GroomingNotificationService;
import com.dogdaycare.service.GroomingPricingService.GroomingEstimate;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import org.mockito.ArgumentCaptor;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.*;

@DataJpaTest(properties = "grooming.notifications.enabled=true")
@ActiveProfiles("test")
@Import(GroomingNotificationService.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class GroomingNotificationIntegrationTest {

    @Autowired
    private GroomingNotificationService notificationService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockBean
    private EmailService emailService;

    // ==========================================
    // Test fixtures
    // ==========================================

    private GroomingRequest createRequest() {

        GroomingRequest request = new GroomingRequest();

        request.setId(100L);
        request.setClientName("Notification Test Customer");
        request.setClientEmail("notification-test@example.test");
        request.setDogName("Buddy");

        return request;
    }

    private GroomingEstimate createEstimate() {

        return new GroomingEstimate(
                GroomingPriceRange.fixed(95),

                Map.of(
                        GroomingAddOn.HAIRCUT,
                        GroomingPriceRange.range(45, 140),

                        GroomingAddOn.NAIL_TRIM_AND_GRIND,
                        GroomingPriceRange.fixed(25)
                ),

                GroomingPriceRange.range(165, 260)
        );
    }

    private TransactionTemplate transactionTemplate() {

        return new TransactionTemplate(
                transactionManager
        );
    }

    // ==========================================
    // Test 1: Successful transaction
    // ==========================================

    @Test
    void sendsRequestConfirmationOnlyAfterCommit() {

        transactionTemplate().executeWithoutResult(status -> {

            notificationService.scheduleRequestConfirmation(
                    createRequest(),
                    createEstimate()
            );

            // The transaction has not yet committed.

            verifyNoInteractions(emailService);
        });

        ArgumentCaptor<String> bodyCaptor =
                ArgumentCaptor.forClass(String.class);

        verify(emailService, times(1)).sendHtmlEmail(
                eq("notification-test@example.test"),
                eq("Grooming Request Received - Fremont Dog Plaza"),
                bodyCaptor.capture()
        );

        assertThat(bodyCaptor.getValue())
                .contains("Notification Test Customer")
                .contains("Buddy")
                .contains("Base Grooming: $95")
                .contains("Haircut: $45 - $140")
                .contains("Nail Trim + Grind: $25")
                .contains("Estimated total: $165 - $260")
                .contains(
                        "<strong>Your grooming request has been received, "
                                + "but your appointment has not yet been confirmed."
                                + "</strong>"
                )
                .contains(
                        "<strong>Please wait for a text or call "
                                + "from our grooming team regarding your appointment."
                                + "</strong>"
                );
    }

    // ==========================================
    // Test 2: Transaction rollback
    // ==========================================

    @Test
    void doesNotSendConfirmationWhenTransactionRollsBack() {

        transactionTemplate().executeWithoutResult(status -> {

            notificationService.scheduleRequestConfirmation(
                    createRequest(),
                    createEstimate()
            );

            status.setRollbackOnly();
        });

        verifyNoInteractions(emailService);
    }

    // ==========================================
    // Test 3: Email delivery failure
    // ==========================================

    @Test
    void emailFailureDoesNotDisruptSuccessfulCommit() {

        doThrow(
                new RuntimeException("Simulated email failure")
        )
                .when(emailService)
                .sendHtmlEmail(
                        anyString(),
                        anyString(),
                        anyString()
                );

        assertDoesNotThrow(() ->

                transactionTemplate()
                        .executeWithoutResult(status -> {

                            notificationService
                                    .scheduleRequestConfirmation(
                                            createRequest(),
                                            createEstimate()
                                    );
                        })
        );

        verify(emailService, times(1)).sendHtmlEmail(
                eq("notification-test@example.test"),
                anyString(),
                anyString()
        );
    }

    // ==========================================
    // Test 4: Notifications disabled
    // ==========================================

    @Test
    void doesNotSendEmailWhenNotificationsAreDisabled() {

        GroomingNotificationService disabledService =
                new GroomingNotificationService(
                        emailService,
                        false
                );

        transactionTemplate().executeWithoutResult(status -> {

            disabledService.scheduleRequestConfirmation(
                    createRequest(),
                    createEstimate()
            );
        });

        verifyNoInteractions(emailService);
    }
}