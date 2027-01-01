package com.dogdaycare.service;

import com.dogdaycare.model.GroomingPriceRange;
import com.dogdaycare.model.GroomingRequest;
import com.dogdaycare.service.GroomingPricingService.GroomingEstimate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.util.HtmlUtils;

@Service
public class GroomingNotificationService {

    private static final Logger log =
            LoggerFactory.getLogger(
                    GroomingNotificationService.class
            );

    private final EmailService emailService;

    private final boolean notificationsEnabled;

    public GroomingNotificationService(
            EmailService emailService,
            @Value("${grooming.notifications.enabled:false}")
            boolean notificationsEnabled
    ) {

        this.emailService = emailService;
        this.notificationsEnabled = notificationsEnabled;
    }

    // ==========================================
    // Grooming request confirmation
    // ==========================================

    public void scheduleRequestConfirmation(
            GroomingRequest request,
            GroomingEstimate estimate
    ) {

        if (!notificationsEnabled) {
            return;
        }

        StringBuilder body = new StringBuilder();

        body.append("<p>Hello ")
                .append(HtmlUtils.htmlEscape(
                        request.getClientName()
                ))
                .append(",</p>");

        body.append("<p>We have received your grooming request for ")
                .append(HtmlUtils.htmlEscape(
                        request.getDogName()
                ))
                .append(". Thank you for choosing Fremont Dog Plaza!</p>");

        body.append("<p>Requested services:</p>");

        body.append("<ul>");

        body.append("<li>Base Grooming: ")
                .append(formatPrice(estimate.basePrice()))
                .append("</li>");

        estimate.addOnPrices().forEach(
                (addOn, price) -> body
                        .append("<li>")
                        .append(HtmlUtils.htmlEscape(
                                addOn.getDisplayName()
                        ))
                        .append(": ")
                        .append(formatPrice(price))
                        .append("</li>")
        );

        body.append("</ul>");

        body.append("<p>Estimated total: ")
                .append(formatPrice(estimate.total()))
                .append("</p>");

        body.append(
                "<p><strong>"
                        + "Your grooming request has been received, "
                        + "but your appointment has not yet been confirmed."
                        + "</strong></p>"
        );

        body.append(
                "<p><strong>"
                        + "Please wait for a text or call "
                        + "from our grooming team regarding your appointment."
                        + "</strong></p>"
        );

        body.append(
                "<p>Thank you,</p>"
                        + "<p>Fremont Dog Plaza</p>"
        );

        sendAfterCommit(
                request.getId(),
                request.getClientEmail(),
                "Grooming Request Received - Fremont Dog Plaza",
                body.toString()
        );
    }

    // ==========================================
    // Send notification after successful commit
    // ==========================================

    private void sendAfterCommit(
            Long requestId,
            String recipient,
            String subject,
            String body
    ) {

        if (!TransactionSynchronizationManager
                .isActualTransactionActive()
                || !TransactionSynchronizationManager
                .isSynchronizationActive()) {

            throw new IllegalStateException(
                    "An active transaction is required "
                            + "for grooming notifications."
            );
        }

        TransactionSynchronizationManager
                .registerSynchronization(
                        new TransactionSynchronization() {

                            @Override
                            public void afterCommit() {

                                try {

                                    emailService.sendHtmlEmail(
                                            recipient,
                                            subject,
                                            body
                                    );

                                } catch (RuntimeException exception) {

                                    log.warn(
                                            "Grooming email delivery failed "
                                                    + "for request ID {}. "
                                                    + "Error type: {}",
                                            requestId,
                                            exception.getClass()
                                                    .getSimpleName()
                                    );
                                }
                            }
                        }
                );
    }

    // ==========================================
    // Format grooming prices
    // ==========================================

    private String formatPrice(GroomingPriceRange price) {

        String minimum = "$"
                + price.minimum()
                .stripTrailingZeros()
                .toPlainString();

        if (price.isFixedPrice()) {
            return minimum;
        }

        return minimum
                + " - $"
                + price.maximum()
                .stripTrailingZeros()
                .toPlainString();
    }
}