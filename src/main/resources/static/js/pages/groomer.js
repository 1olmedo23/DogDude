document.addEventListener('DOMContentLoaded', function () {

    const tabs = document.querySelectorAll(
        '#groomerTabs button[data-bs-toggle="tab"]'
    );

    if (!tabs.length || !window.bootstrap) {
        return;
    }

    function activateFromHash() {
        const hash = window.location.hash;

        if (!hash) {
            return;
        }

        const target = Array.from(tabs).find(
            tab => tab.dataset.bsTarget === hash
        );

        if (target) {
            bootstrap.Tab.getOrCreateInstance(target).show();
        }
    }

    tabs.forEach(function (tab) {

        tab.addEventListener('shown.bs.tab', function (event) {

            const target = event.target.dataset.bsTarget;

            if (target) {
                window.history.replaceState(null, '', target);
            }

        });

    });

    activateFromHash();

    window.addEventListener('hashchange', activateFromHash);

});

// ==========================================
// Groomer service adjustments and scheduling
// ==========================================

document.addEventListener('DOMContentLoaded', function () {

    const csrfToken = document.querySelector(
        'meta[name="_csrf"]'
    )?.content;

    const csrfHeader = document.querySelector(
        'meta[name="_csrf_header"]'
    )?.content;

    const nailServices = new Set([
        'NAIL_TRIM',
        'NAIL_GRIND',
        'NAIL_TRIM_AND_GRIND'
    ]);

    const moneyFormatter = new Intl.NumberFormat('en-US', {
        style: 'currency',
        currency: 'USD',
        minimumFractionDigits: 0,
        maximumFractionDigits: 2
    });

    // ==========================================
    // Shared helpers
    // ==========================================

    function formatPrice(price) {

        const minimum = moneyFormatter.format(
            price.minimum
        );

        const maximum = moneyFormatter.format(
            price.maximum
        );

        return Number(price.minimum)
        === Number(price.maximum)
            ? minimum
            : `${minimum} – ${maximum}`;
    }

    async function postJson(url, body, signal) {

        if (!csrfToken || !csrfHeader) {

            throw new Error(
                'Your session may have expired. '
                + 'Please refresh the page.'
            );
        }

        const response = await fetch(url, {

            method: 'POST',

            credentials: 'same-origin',

            headers: {
                'Content-Type': 'application/json',
                'Accept': 'application/json',
                [csrfHeader]: csrfToken
            },

            body: JSON.stringify(body),

            signal: signal

        });

        const contentType =
            response.headers.get('content-type')
            || '';

        if (
            response.redirected
            || !contentType.includes('application/json')
        ) {

            throw new Error(
                'Unable to process the request. '
                + 'Please refresh the page.'
            );
        }

        const result = await response.json();

        if (!response.ok) {

            const error = new Error(
                result.message
                || 'Unable to process the request.'
            );

            error.status = response.status;

            throw error;
        }

        return result;
    }

    // ==========================================
// Coordinate appointment management actions
// ==========================================

    function syncAppointmentActions(modal) {

        const actions = [
            ['[data-reschedule-form]', '[data-reschedule-toggle]'],
            ['[data-cancellation-form]', '[data-cancellation-toggle]'],
            ['[data-completion-form]', '[data-completion-toggle]']
        ].map(([formSelector, toggleSelector]) => ({

            form: modal.querySelector(formSelector),

            toggle: modal.querySelector(toggleSelector)

        })).filter(action => action.form && action.toggle);

        actions.forEach(function (action) {

            action.toggle.disabled =
                action.form.dataset.appointmentBusy === 'true'
                || actions.some(other =>
                    other !== action && !other.form.hidden
                );
        });
    }

    // ==========================================
    // Initialize each grooming request
    // ==========================================

    document.querySelectorAll(
        '[data-service-adjustment]'
    ).forEach(function (editor) {

        const modal = editor.closest(
            '.groomer-request-modal'
        );

        const toggle = editor.querySelector(
            '[data-adjustment-toggle]'
        );

        const panel = editor.querySelector(
            '[data-adjustment-panel]'
        );

        const choices = Array.from(
            editor.querySelectorAll(
                '[data-adjustment-choice]'
            )
        );

        const resetButton = editor.querySelector(
            '[data-adjustment-reset]'
        );

        const itemsContainer = editor.querySelector(
            '[data-adjustment-items]'
        );

        const total = editor.querySelector(
            '[data-adjustment-total]'
        );

        const status = editor.querySelector(
            '[data-adjustment-status]'
        );

        const form = modal.querySelector(
            '[data-appointment-form]'
        );

        if (!form) {

            return;
        }

        const dateInput = form.querySelector(
            '[data-appointment-date]'
        );

        const timeInput = form.querySelector(
            '[data-appointment-time]'
        );

        const overlapMessage = form.querySelector(
            '[data-appointment-overlap]'
        );

        const slotStatus = form.querySelector(
            '[data-appointment-slot-status]'
        );

        const appointmentTotal = form.querySelector(
            '[data-appointment-total]'
        );

        const pricingStatus = form.querySelector(
            '[data-appointment-pricing-status]'
        );

        const approvalError = form.querySelector(
            '[data-appointment-error]'
        );

        const approveButton = form.querySelector(
            '[data-appointment-approve]'
        );

        const originalChoices = new Set(
            choices
                .filter(choice => choice.checked)
                .map(choice => choice.value)
        );

        let activeEstimateRequest = null;

        let activeOverlapRequest = null;

        let previewReady = false;

        let slotReady = false;

        let submitting = false;

        // ==========================================
        // Read currently selected services
        // ==========================================

        function selectedAddOns() {

            return choices
                .filter(choice => choice.checked)
                .map(choice => choice.value);
        }

        function restoreOriginalChoices() {

            choices.forEach(function (choice) {

                choice.checked = originalChoices.has(
                    choice.value
                );

            });
        }

        function updateApproveButton() {

            approveButton.disabled =
                submitting
                || modal.dataset.lifecycleBusy === 'true'
                || !previewReady
                || !slotReady
                || !dateInput.value
                || !timeInput.value;
        }

        modal.addEventListener(
            'groomer:lifecycle-busy',
            updateApproveButton
        );

        function clearApprovalError() {

            approvalError.hidden = true;

            approvalError.textContent = '';
        }

        function showApprovalError(message) {

            approvalError.textContent = message;

            approvalError.hidden = false;
        }

        // ==========================================
        // Manage outstanding requests
        // ==========================================

        function cancelEstimate() {

            if (activeEstimateRequest) {

                activeEstimateRequest.abort();

                activeEstimateRequest = null;
            }
        }

        function cancelOverlapCheck() {

            if (activeOverlapRequest) {

                activeOverlapRequest.abort();

                activeOverlapRequest = null;
            }
        }

        // ==========================================
        // Display pricing information
        // ==========================================

        function showPricingStatus(message, isError) {

            status.textContent = message;

            pricingStatus.textContent = message;

            status.classList.toggle(
                'text-danger',
                isError
            );

            pricingStatus.classList.toggle(
                'text-danger',
                isError
            );
        }

        function renderEstimate(estimate) {

            itemsContainer.replaceChildren();

            estimate.items.forEach(function (item) {

                const row = document.createElement('div');

                row.className = 'groomer-service-row';

                const name = document.createElement('span');

                name.textContent = item.serviceName;

                const price = document.createElement('strong');

                price.textContent = formatPrice(
                    item.price
                );

                row.append(name, price);

                itemsContainer.appendChild(row);
            });

            const formattedTotal = formatPrice(
                estimate.total
            );

            total.textContent = formattedTotal;

            appointmentTotal.textContent = formattedTotal;
        }

        // ==========================================
        // Recalculate the current service estimate
        // ==========================================

        async function refreshEstimate() {

            cancelEstimate();

            previewReady = false;

            updateApproveButton();

            itemsContainer.replaceChildren();

            total.textContent = '—';

            appointmentTotal.textContent = '—';

            showPricingStatus(
                'Calculating estimate…',
                false
            );

            const controller = new AbortController();

            activeEstimateRequest = controller;

            try {

                const estimate = await postJson(
                    editor.dataset.estimateUrl,
                    {
                        addOns: selectedAddOns()
                    },
                    controller.signal
                );

                if (
                    controller.signal.aborted
                    || activeEstimateRequest !== controller
                ) {

                    return;
                }

                renderEstimate(estimate);

                previewReady = true;

                showPricingStatus('', false);

            } catch (error) {

                if (
                    error.name === 'AbortError'
                    || activeEstimateRequest !== controller
                ) {

                    return;
                }

                showPricingStatus(
                    error.message
                    || 'Unable to calculate the estimate.',
                    true
                );

            } finally {

                if (activeEstimateRequest === controller) {

                    activeEstimateRequest = null;

                    updateApproveButton();
                }
            }
        }

        // ==========================================
        // Appointment overlap information
        // ==========================================

        function showSlotStatus(message, isError) {

            slotStatus.textContent = message;

            slotStatus.hidden = !message;

            slotStatus.classList.toggle(
                'text-danger',
                isError
            );

            slotStatus.classList.toggle(
                'text-muted',
                !isError
            );
        }

        async function checkOverlappingAppointments() {

            cancelOverlapCheck();

            slotReady = false;

            updateApproveButton();

            overlapMessage.hidden = true;

            overlapMessage.textContent = '';

            showSlotStatus('', false);

            clearApprovalError();

            if (!dateInput.value || !timeInput.value) {

                return;
            }

            showSlotStatus(
                'Checking existing appointments…',
                false
            );

            const controller = new AbortController();

            activeOverlapRequest = controller;

            try {

                const result = await postJson(
                    form.dataset.overlapUrl,
                    {
                        appointmentDate: dateInput.value,
                        appointmentTime: timeInput.value
                    },
                    controller.signal
                );

                if (
                    controller.signal.aborted
                    || activeOverlapRequest !== controller
                ) {

                    return;
                }

                const dogNames = result.dogNames || [];

                if (dogNames.length > 0) {

                    const names = new Intl.ListFormat(
                        'en-US',
                        {
                            style: 'long',
                            type: 'conjunction'
                        }
                    ).format(dogNames);

                    overlapMessage.textContent =
                        `You have ${names} scheduled `
                        + 'for this date and time.';

                    overlapMessage.hidden = false;
                }

                // Overlapping appointments are informational.
                // They do not prevent approval.

                slotReady = true;

                showSlotStatus('', false);

            } catch (error) {

                if (
                    error.name === 'AbortError'
                    || activeOverlapRequest !== controller
                ) {

                    return;
                }

                // A failed availability lookup must not
                // act as an appointment capacity restriction.

                if (
                    error.status !== 400
                    && error.status !== 404
                    && error.status !== 409
                    && error.status !== 403
                    && error.status !== 401
                ) {

                    slotReady = true;

                    showSlotStatus(
                        'Existing appointments could not be checked. '
                        + 'You can still submit for approval.',
                        true
                    );

                } else {

                    showSlotStatus(
                        error.message,
                        true
                    );
                }

            } finally {

                if (activeOverlapRequest === controller) {

                    activeOverlapRequest = null;

                    updateApproveButton();
                }
            }
        }

        // ==========================================
        // Open or discard service adjustments
        // ==========================================

        function closeAdjustment(recalculate) {

            cancelEstimate();

            restoreOriginalChoices();

            panel.hidden = true;

            toggle.textContent = 'Adjust Services';

            toggle.setAttribute(
                'aria-expanded',
                'false'
            );

            itemsContainer.replaceChildren();

            total.textContent = '—';

            showPricingStatus('', false);

            previewReady = false;

            appointmentTotal.textContent = '—';

            updateApproveButton();

            if (recalculate) {

                refreshEstimate();
            }
        }

        toggle.addEventListener('click', function () {

            if (submitting) {

                return;
            }

            if (!panel.hidden) {

                closeAdjustment(true);

                return;
            }

            panel.hidden = false;

            toggle.textContent = 'Cancel Adjustments';

            toggle.setAttribute(
                'aria-expanded',
                'true'
            );

            refreshEstimate();
        });

        // ==========================================
        // Update selected services
        // ==========================================

        choices.forEach(function (choice) {

            choice.addEventListener('change', function () {

                if (
                    choice.checked
                    && nailServices.has(choice.value)
                ) {

                    choices.forEach(function (other) {

                        if (
                            other !== choice
                            && nailServices.has(other.value)
                        ) {

                            other.checked = false;
                        }
                    });
                }

                clearApprovalError();

                refreshEstimate();
            });
        });

        resetButton.addEventListener('click', function () {

            restoreOriginalChoices();

            clearApprovalError();

            refreshEstimate();
        });

        // ==========================================
        // Check date and time selections
        // ==========================================

        dateInput.addEventListener(
            'change',
            checkOverlappingAppointments
        );

        timeInput.addEventListener(
            'change',
            checkOverlappingAppointments
        );

        // ==========================================
        // Disable inputs during appointment approval
        // ==========================================

        function setSubmitting(value) {

            submitting = value;

            modal.dataset.lifecycleBusy = String(value);

            modal.dispatchEvent(
                new Event('groomer:lifecycle-busy')
            );

            dateInput.disabled = value;

            timeInput.disabled = value;

            toggle.disabled = value;

            resetButton.disabled = value;

            choices.forEach(function (choice) {

                choice.disabled = value;
            });

            approveButton.textContent = value
                ? 'Approving…'
                : 'Approve & Schedule';

            updateApproveButton();
        }

        // ==========================================
        // Approve and schedule the request
        // ==========================================

        form.addEventListener('submit', async function (event) {

            event.preventDefault();

            if (
                submitting
                || modal.dataset.lifecycleBusy === 'true'
                || !previewReady
                || !slotReady
                || !form.reportValidity()
            ) {

                return;
            }

            clearApprovalError();

            // Capture selected values before disabling inputs.

            const approval = {

                appointmentDate: dateInput.value,

                appointmentTime: timeInput.value,

                addOns: selectedAddOns()

            };

            setSubmitting(true);

            try {

                await postJson(
                    form.dataset.approvalUrl,
                    approval
                );

                // The request is now scheduled.
                // Refresh the dashboard and its counts.

                window.location.reload();

            } catch (error) {

                showApprovalError(
                    error.message
                    || 'Unable to approve this appointment.'
                );

                if (error.status === 409) {

                    previewReady = false;
                }

                setSubmitting(false);
            }
        });

        // ==========================================
        // Request modal lifecycle
        // ==========================================

        modal.addEventListener(
            'shown.bs.modal',
            function () {

                // Calculate even when the groomer does not
                // need to manually adjust the services.

                refreshEstimate();
            }
        );

        modal.addEventListener(
            'hide.bs.modal',
            function (event) {

                // Keep approval feedback visible while
                // the server is processing the request.

                if (submitting) {

                    event.preventDefault();
                }
            }
        );

        modal.addEventListener(
            'hidden.bs.modal',
            function () {

                cancelOverlapCheck();

                closeAdjustment(false);

                form.reset();

                slotReady = false;

                overlapMessage.hidden = true;

                overlapMessage.textContent = '';

                showSlotStatus('', false);

                clearApprovalError();

                updateApproveButton();
            }
        );
    });

    // ==========================================
// Grooming request denial
// ==========================================

    document.querySelectorAll(
        '[data-denial-form]'
    ).forEach(function (form) {

        const modal = form.closest(
            '.groomer-request-modal'
        );

        const toggle = modal.querySelector(
            '[data-denial-toggle]'
        );

        const reasonInput = form.querySelector(
            '[data-denial-reason]'
        );

        const characterCount = form.querySelector(
            '[data-denial-character-count]'
        );

        const cancelButton = form.querySelector(
            '[data-denial-cancel]'
        );

        const confirmButton = form.querySelector(
            '[data-denial-confirm]'
        );

        const errorMessage = form.querySelector(
            '[data-denial-error]'
        );

        let denying = false;

        // ==========================================
        // Update denial controls
        // ==========================================

        function updateDenialControls() {

            const busy =
                denying
                || modal.dataset.lifecycleBusy === 'true';

            const reason = reasonInput.value.trim();

            characterCount.textContent =
                reasonInput.value.length;

            toggle.disabled = busy;

            reasonInput.disabled = busy;

            cancelButton.disabled = busy;

            confirmButton.disabled =
                busy
                || reason.length === 0
                || reason.length > 500;
        }

        modal.addEventListener(
            'groomer:lifecycle-busy',
            updateDenialControls
        );

        function clearDenialError() {

            errorMessage.textContent = '';

            errorMessage.hidden = true;
        }

        function showDenialError(message) {

            errorMessage.textContent = message;

            errorMessage.hidden = false;
        }

        function setDenying(value) {

            denying = value;

            modal.dataset.lifecycleBusy =
                String(value);

            confirmButton.textContent = value
                ? 'Denying…'
                : 'Confirm Denial';

            modal.dispatchEvent(
                new Event('groomer:lifecycle-busy')
            );

            updateDenialControls();
        }

        // ==========================================
        // Close denial form
        // ==========================================

        function closeDenialForm() {

            if (denying) {

                return;
            }

            form.reset();

            form.hidden = true;

            toggle.textContent = 'Deny Request';

            toggle.setAttribute(
                'aria-expanded',
                'false'
            );

            clearDenialError();

            updateDenialControls();
        }

        // ==========================================
        // Display denial form
        // ==========================================

        toggle.addEventListener('click', function () {

            if (modal.dataset.lifecycleBusy === 'true') {

                return;
            }

            if (!form.hidden) {

                closeDenialForm();

                return;
            }

            form.hidden = false;

            toggle.textContent = 'Close Denial Form';

            toggle.setAttribute(
                'aria-expanded',
                'true'
            );

            updateDenialControls();

            reasonInput.focus();
        });

        reasonInput.addEventListener('input', function () {

            clearDenialError();

            updateDenialControls();
        });

        cancelButton.addEventListener(
            'click',
            closeDenialForm
        );

        // ==========================================
        // Submit denial
        // ==========================================

        form.addEventListener('submit', async function (event) {

            event.preventDefault();

            if (
                denying
                || modal.dataset.lifecycleBusy === 'true'
            ) {

                return;
            }

            const reason = reasonInput.value.trim();

            if (!reason || reason.length > 500) {

                showDenialError(
                    'Please enter a valid denial reason.'
                );

                return;
            }

            clearDenialError();

            setDenying(true);

            try {

                await postJson(
                    form.dataset.denialUrl,
                    {
                        reason: reason
                    }
                );

                // Refresh request cards and dashboard counts.

                window.location.reload();

            } catch (error) {

                showDenialError(
                    error.message
                    || 'Unable to deny this request.'
                );

                setDenying(false);
            }
        });

        // ==========================================
        // Reset when closing request details
        // ==========================================

        modal.addEventListener(
            'hide.bs.modal',
            function (event) {

                if (denying) {

                    event.preventDefault();
                }
            }
        );

        modal.addEventListener(
            'hidden.bs.modal',
            closeDenialForm
        );

        updateDenialControls();
    });

    // ==========================================
// Grooming appointment rescheduling
// ==========================================

    document.querySelectorAll(
        '[data-reschedule-form]'
    ).forEach(function (form) {

        const modal = form.closest(
            '.groomer-request-modal'
        );

        const toggle = modal.querySelector(
            '[data-reschedule-toggle]'
        );

        const dateInput = form.querySelector(
            '[data-reschedule-date]'
        );

        const timeInput = form.querySelector(
            '[data-reschedule-time]'
        );

        const overlapMessage = form.querySelector(
            '[data-reschedule-overlap]'
        );

        const slotStatus = form.querySelector(
            '[data-reschedule-status]'
        );

        const errorMessage = form.querySelector(
            '[data-reschedule-error]'
        );

        const cancelButton = form.querySelector(
            '[data-reschedule-cancel]'
        );

        const submitButton = form.querySelector(
            '[data-reschedule-submit]'
        );

        const originalDate = dateInput.value;
        const originalTime = timeInput.value;

        let activeOverlapRequest = null;

        let checkedSlot = null;

        let submitting = false;

        // ==========================================
        // Form state
        // ==========================================

        function currentSlot() {

            return `${dateInput.value}|${timeInput.value}`;
        }

        function appointmentChanged() {

            return dateInput.value !== originalDate
                || timeInput.value !== originalTime;
        }

        function updateSubmitButton() {

            submitButton.disabled =
                submitting
                || form.hidden
                || !appointmentChanged()
                || !dateInput.value
                || !timeInput.value
                || checkedSlot !== currentSlot();

            syncAppointmentActions(modal);
        }

        function showSlotStatus(message, isError) {

            slotStatus.textContent = message;

            slotStatus.hidden = !message;

            slotStatus.classList.toggle(
                'text-danger',
                isError
            );

            slotStatus.classList.toggle(
                'text-muted',
                !isError
            );
        }

        function clearError() {

            errorMessage.textContent = '';

            errorMessage.hidden = true;
        }

        function showError(message) {

            errorMessage.textContent = message;

            errorMessage.hidden = false;
        }

        function cancelOverlapCheck() {

            if (activeOverlapRequest) {

                activeOverlapRequest.abort();

                activeOverlapRequest = null;
            }
        }

        function clearOverlapMessage() {

            overlapMessage.textContent = '';

            overlapMessage.hidden = true;
        }

        // ==========================================
        // Check overlapping appointments
        // ==========================================

        async function checkOverlaps() {

            cancelOverlapCheck();

            checkedSlot = null;

            clearOverlapMessage();

            clearError();

            showSlotStatus('', false);

            updateSubmitButton();

            if (
                form.hidden
                || submitting
                || !dateInput.value
                || !timeInput.value
                || !dateInput.validity.valid
                || !timeInput.validity.valid
            ) {

                return;
            }

            const selectedSlot = currentSlot();

            const controller = new AbortController();

            activeOverlapRequest = controller;

            showSlotStatus(
                'Checking existing appointments…',
                false
            );

            try {

                const result = await postJson(
                    form.dataset.overlapUrl,
                    {
                        appointmentDate: dateInput.value,
                        appointmentTime: timeInput.value
                    },
                    controller.signal
                );

                // Ignore outdated responses.

                if (
                    controller.signal.aborted
                    || activeOverlapRequest !== controller
                    || selectedSlot !== currentSlot()
                ) {

                    return;
                }

                const dogNames = result.dogNames || [];

                if (dogNames.length > 0) {

                    const names = new Intl.ListFormat(
                        'en-US',
                        {
                            style: 'long',
                            type: 'conjunction'
                        }
                    ).format(dogNames);

                    overlapMessage.textContent =
                        `You have ${names} scheduled `
                        + 'for this date and time.';

                    overlapMessage.hidden = false;
                }

                // Overlaps are informational only.

                checkedSlot = selectedSlot;

                showSlotStatus('', false);

            } catch (error) {

                if (
                    error.name === 'AbortError'
                    || activeOverlapRequest !== controller
                    || selectedSlot !== currentSlot()
                ) {

                    return;
                }

                // Match the existing approval workflow:
                // a failed informational lookup does not
                // impose an appointment capacity restriction.

                if (
                    error.status !== 400
                    && error.status !== 404
                    && error.status !== 409
                    && error.status !== 403
                    && error.status !== 401
                ) {

                    checkedSlot = selectedSlot;

                    showSlotStatus(
                        'Existing appointments could not be checked. '
                        + 'You can still save the appointment.',
                        true
                    );

                } else {

                    showSlotStatus(
                        error.message,
                        true
                    );
                }

            } finally {

                if (activeOverlapRequest === controller) {

                    activeOverlapRequest = null;

                    updateSubmitButton();
                }
            }
        }

        // ==========================================
        // Open and discard rescheduling
        // ==========================================

        function closeRescheduleForm() {

            if (submitting) {

                return;
            }

            cancelOverlapCheck();

            form.reset();

            form.hidden = true;

            checkedSlot = null;

            toggle.textContent = 'Reschedule Appointment';

            toggle.setAttribute(
                'aria-expanded',
                'false'
            );

            clearOverlapMessage();

            clearError();

            showSlotStatus('', false);

            updateSubmitButton();
        }

        toggle.addEventListener('click', function () {

            if (submitting || toggle.disabled) {

                return;
            }

            if (!form.hidden) {

                closeRescheduleForm();

                return;
            }

            form.hidden = false;

            toggle.textContent = 'Close Rescheduling';

            toggle.setAttribute(
                'aria-expanded',
                'true'
            );

            dateInput.focus();

            checkOverlaps();
        });

        cancelButton.addEventListener(
            'click',
            closeRescheduleForm
        );

        dateInput.addEventListener(
            'input',
            checkOverlaps
        );

        timeInput.addEventListener(
            'input',
            checkOverlaps
        );

        // ==========================================
        // Submission state
        // ==========================================

        function setSubmitting(value) {

            submitting = value;

            form.dataset.appointmentBusy = String(value);

            dateInput.disabled = value;

            timeInput.disabled = value;

            cancelButton.disabled = value;

            submitButton.textContent = value
                ? 'Saving…'
                : 'Save Changes';

            updateSubmitButton();
        }

        // ==========================================
        // Save the rescheduled appointment
        // ==========================================

        form.addEventListener('submit', async function (event) {

            event.preventDefault();

            if (
                submitting
                || form.hidden
                || !appointmentChanged()
                || checkedSlot !== currentSlot()
                || !form.reportValidity()
            ) {

                return;
            }

            clearError();

            const appointment = {

                appointmentDate: dateInput.value,

                appointmentTime: timeInput.value
            };

            const confirmed = window.confirm(
                'Reschedule this grooming appointment to '
                + appointment.appointmentDate
                + ' at '
                + appointment.appointmentTime
                + '?'
            );

            if (!confirmed) {

                return;
            }

            setSubmitting(true);

            try {

                await postJson(
                    form.dataset.rescheduleUrl,
                    appointment
                );

                // Keep the Appointments tab active
                // after refreshing the dashboard.

                window.history.replaceState(
                    null,
                    '',
                    '#appointments'
                );

                window.location.reload();

            } catch (error) {

                showError(
                    error.message
                    || 'Unable to reschedule this appointment.'
                );

                if (error.status === 409) {

                    checkedSlot = null;
                }

                setSubmitting(false);
            }
        });

        // ==========================================
        // Appointment modal lifecycle
        // ==========================================

        modal.addEventListener(
            'hide.bs.modal',
            function (event) {

                if (submitting) {

                    event.preventDefault();
                }
            }
        );

        modal.addEventListener(
            'hidden.bs.modal',
            closeRescheduleForm
        );

        updateSubmitButton();
    });

    // ==========================================
// Grooming appointment cancellation
// ==========================================

    document.querySelectorAll(
        '[data-cancellation-form]'
    ).forEach(function (form) {

        const modal = form.closest(
            '.groomer-request-modal'
        );

        const toggle = modal.querySelector(
            '[data-cancellation-toggle]'
        );

        const rescheduleForm = modal.querySelector(
            '[data-reschedule-form]'
        );

        const reasonInput = form.querySelector(
            '[data-cancellation-reason]'
        );

        const characterCount = form.querySelector(
            '[data-cancellation-character-count]'
        );

        const backButton = form.querySelector(
            '[data-cancellation-back]'
        );

        const confirmButton = form.querySelector(
            '[data-cancellation-confirm]'
        );

        const errorMessage = form.querySelector(
            '[data-cancellation-error]'
        );

        let canceling = false;

        // ==========================================
        // Cancellation controls
        // ==========================================

        function updateCancellationControls() {

            const reason = reasonInput.value.trim();

            characterCount.textContent =
                reasonInput.value.length;

            reasonInput.disabled = canceling;

            backButton.disabled = canceling;

            confirmButton.disabled =
                canceling
                || form.hidden
                || reason.length === 0
                || reason.length > 500;

            form.dataset.appointmentBusy = String(canceling);

            syncAppointmentActions(modal);
        }

        function clearCancellationError() {

            errorMessage.textContent = '';

            errorMessage.hidden = true;
        }

        function showCancellationError(message) {

            errorMessage.textContent = message;

            errorMessage.hidden = false;
        }

        // ==========================================
        // Submission state
        // ==========================================

        function setCanceling(value) {

            canceling = value;

            confirmButton.textContent = value
                ? 'Canceling Appointment…'
                : 'Confirm Cancellation';

            updateCancellationControls();
        }

        // ==========================================
        // Close cancellation form
        // ==========================================

        function closeCancellationForm() {

            if (canceling) {

                return;
            }

            form.reset();

            form.hidden = true;

            toggle.textContent = 'Cancel Appointment';

            toggle.setAttribute(
                'aria-expanded',
                'false'
            );

            clearCancellationError();

            updateCancellationControls();
        }

        // ==========================================
        // Open cancellation form
        // ==========================================

        toggle.addEventListener('click', function () {

            if (
                canceling
                || toggle.disabled
                || (rescheduleForm && !rescheduleForm.hidden)
            ) {

                return;
            }

            if (!form.hidden) {

                closeCancellationForm();

                return;
            }

            form.hidden = false;

            toggle.textContent = 'Close Cancellation Form';

            toggle.setAttribute(
                'aria-expanded',
                'true'
            );

            updateCancellationControls();

            reasonInput.focus();
        });

        reasonInput.addEventListener('input', function () {

            clearCancellationError();

            updateCancellationControls();
        });

        backButton.addEventListener(
            'click',
            closeCancellationForm
        );

        // ==========================================
        // Confirm appointment cancellation
        // ==========================================

        form.addEventListener('submit', async function (event) {

            event.preventDefault();

            if (
                canceling
                || form.hidden
                || (rescheduleForm && !rescheduleForm.hidden)
            ) {

                return;
            }

            const reason = reasonInput.value.trim();

            if (!reason || reason.length > 500) {

                showCancellationError(
                    'Please enter a valid cancellation reason.'
                );

                return;
            }

            clearCancellationError();

            setCanceling(true);

            try {

                await postJson(
                    form.dataset.cancellationUrl,
                    {
                        reason: reason
                    }
                );

                // Remain on the Appointments tab.

                window.history.replaceState(
                    null,
                    '',
                    '#appointments'
                );

                window.location.reload();

            } catch (error) {

                showCancellationError(
                    error.message
                    || 'Unable to cancel this appointment.'
                );

                setCanceling(false);
            }
        });

        // ==========================================
        // Appointment modal lifecycle
        // ==========================================

        modal.addEventListener(
            'hide.bs.modal',
            function (event) {

                if (canceling) {

                    event.preventDefault();
                }
            }
        );

        modal.addEventListener(
            'hidden.bs.modal',
            closeCancellationForm
        );

        updateCancellationControls();
    });

    // ==========================================
// Grooming appointment completion
// ==========================================

    document.querySelectorAll(
        '[data-completion-form]'
    ).forEach(function (form) {

        const modal = form.closest('.groomer-request-modal');

        const toggle = modal.querySelector('[data-completion-toggle]');

        const editor = form.querySelector('[data-completion-editor]');

        const itemsContainer = form.querySelector('[data-completion-items]');

        const itemTemplate = form.querySelector('[data-completion-item-template]');

        const noteInput = form.querySelector('[data-completion-note]');

        const total = form.querySelector('[data-completion-total]');

        const statusMessage = form.querySelector('[data-completion-status]');

        const errorMessage = form.querySelector('[data-completion-error]');

        const backButton = form.querySelector('[data-completion-back]');

        const confirmButton = form.querySelector('[data-completion-confirm]');

        let rows = [];

        let activeOptionsRequest = null;

        let submitting = false;

        // ==========================================
        // Completion feedback
        // ==========================================

        function showError(message) {

            errorMessage.textContent = message;

            errorMessage.hidden = !message;
        }

        function showStatus(message) {

            statusMessage.textContent = message;

            statusMessage.hidden = !message;
        }

        // ==========================================
        // Resolve final service price
        // ==========================================

        function getPriceInCents(row) {

            if (row.fixed) {

                return row.minimum;
            }

            const value = row.priceInput.value.trim();

            // Only whole-dollar amounts are accepted.

            if (!/^\d+$/.test(value)) {

                return null;
            }

            const cents = Number(value) * 100;

            if (
                !Number.isSafeInteger(cents)
                || cents < row.minimum
                || cents > row.maximum
            ) {

                return null;
            }

            return cents;
        }

        // ==========================================
        // Calculate final total and update controls
        // ==========================================

        function updateCompletionControls() {

            let valid = rows.length > 0 && !editor.hidden;

            let totalCents = 0;

            const addOns = [];

            const finalPrices = {};

            for (const row of rows) {

                const selected =
                    row.base || row.choice.checked;

                const editablePrice =
                    selected && !row.fixed;

                row.choice.disabled =
                    submitting || row.base;

                row.pricePanel.hidden =
                    !editablePrice;

                row.priceInput.disabled =
                    submitting || !editablePrice;

                row.priceInput.required =
                    editablePrice;

                const cents = selected
                    ? getPriceInCents(row)
                    : null;

                row.priceInput.classList.toggle(
                    'is-invalid',
                    editablePrice
                    && cents === null
                    && row.priceInput.value !== ''
                );

                if (!selected) {

                    continue;
                }

                if (!row.base) {

                    addOns.push(row.choice.value);
                }

                if (cents === null) {

                    valid = false;

                    continue;
                }

                totalCents += cents;

                if (!row.fixed) {

                    finalPrices[row.choice.value] =
                        cents / 100;
                }
            }

            total.textContent = valid
                ? moneyFormatter.format(totalCents / 100)
                : '—';

            noteInput.disabled = submitting;

            backButton.disabled = submitting;

            confirmButton.disabled =
                submitting
                || form.hidden
                || !valid
                || noteInput.value.trim().length > 500;

            confirmButton.textContent = submitting
                ? 'Completing…'
                : 'Confirm Completion';

            form.dataset.appointmentBusy =
                String(submitting);

            syncAppointmentActions(modal);

            return {
                valid: valid
                    && noteInput.value.trim().length <= 500,

                totalCents: totalCents,

                addOns: addOns,

                finalPrices: finalPrices,

                completionNote: noteInput.value.trim()
            };
        }

        // ==========================================
        // Render available grooming services
        // ==========================================

        function renderOptions(items) {

            rows = [];

            itemsContainer.replaceChildren();

            if (
                !Array.isArray(items)
                || !items.some(item =>
                    item.serviceCode === 'BASE_GROOMING'
                )
            ) {

                throw new Error(
                    'Completion pricing is unavailable.'
                );
            }

            items.forEach(function (item, index) {

                const fragment =
                    itemTemplate.content.cloneNode(true);

                const choice =
                    fragment.querySelector('[data-final-choice]');

                const name =
                    fragment.querySelector('[data-final-name]');

                const price =
                    fragment.querySelector('[data-final-range]');

                const pricePanel =
                    fragment.querySelector('[data-final-price-panel]');

                const priceInput =
                    fragment.querySelector('[data-final-price]');

                const priceLabel =
                    fragment.querySelector('[data-final-price-label]');

                const base =
                    item.serviceCode === 'BASE_GROOMING';

                const minimum =
                    Math.round(Number(item.price.minimum) * 100);

                const maximum =
                    Math.round(Number(item.price.maximum) * 100);

                const fixed = minimum === maximum;

                choice.id =
                    form.id + '-service-' + index;

                choice.value = item.serviceCode;

                choice.checked = base || item.agreed;

                name.htmlFor = choice.id;

                name.textContent = item.serviceName;

                price.textContent =
                    (base ? 'Required · ' : '')
                    + (fixed ? 'Fixed price: ' : 'Allowed range: ')
                    + formatPrice(item.price);

                priceInput.id = choice.id + '-price';

                priceLabel.htmlFor = priceInput.id;

                priceLabel.textContent =
                    'Final price for ' + item.serviceName;

                const row = {
                    choice,
                    pricePanel,
                    priceInput,
                    base,
                    fixed,
                    minimum,
                    maximum
                };

                rows.push(row);

                // Prevent conflicting nail services.

                choice.addEventListener('change', function () {

                    if (
                        choice.checked
                        && nailServices.has(choice.value)
                    ) {

                        rows.forEach(function (other) {

                            if (
                                other !== row
                                && nailServices.has(other.choice.value)
                            ) {

                                other.choice.checked = false;
                            }
                        });
                    }

                    showError('');

                    updateCompletionControls();
                });

                priceInput.addEventListener('input', function () {

                    showError('');

                    updateCompletionControls();
                });

                itemsContainer.appendChild(fragment);
            });
        }

        // ==========================================
        // Load completion pricing from the server
        // ==========================================

        async function loadOptions() {

            const controller = new AbortController();

            activeOptionsRequest = controller;

            showError('');

            showStatus('Loading final service options…');

            try {

                const result = await postJson(
                    form.dataset.completionOptionsUrl,
                    {},
                    controller.signal
                );

                if (
                    controller.signal.aborted
                    || activeOptionsRequest !== controller
                    || form.hidden
                ) {

                    return;
                }

                renderOptions(result.items);

                editor.hidden = false;

            } catch (error) {

                if (
                    controller.signal.aborted
                    || activeOptionsRequest !== controller
                ) {

                    return;
                }

                showError(
                    error.message
                    || 'Unable to load final service options.'
                );

            } finally {

                if (activeOptionsRequest === controller) {

                    activeOptionsRequest = null;

                    showStatus('');

                    updateCompletionControls();
                }
            }
        }

        // ==========================================
        // Close completion form and discard changes
        // ==========================================

        function closeCompletionForm() {

            if (submitting) {

                return;
            }

            if (activeOptionsRequest) {

                activeOptionsRequest.abort();

                activeOptionsRequest = null;
            }

            form.reset();

            rows = [];

            itemsContainer.replaceChildren();

            editor.hidden = true;

            form.hidden = true;

            toggle.textContent = 'Complete Appointment';

            toggle.setAttribute(
                'aria-expanded',
                'false'
            );

            showError('');

            showStatus('');

            updateCompletionControls();
        }

        // ==========================================
        // Open completion form
        // ==========================================

        toggle.addEventListener('click', function () {

            if (submitting || toggle.disabled) {

                return;
            }

            if (!form.hidden) {

                closeCompletionForm();

                return;
            }

            form.hidden = false;

            toggle.textContent = 'Close Completion Form';

            toggle.setAttribute(
                'aria-expanded',
                'true'
            );

            updateCompletionControls();

            form.scrollIntoView({
                block: 'start'
            });

            loadOptions();
        });

        backButton.addEventListener('click', function () {

            closeCompletionForm();

            toggle.focus();
        });

        noteInput.addEventListener('input', function () {

            showError('');

            updateCompletionControls();
        });

        // ==========================================
        // Confirm grooming appointment completion
        // ==========================================

        form.addEventListener('submit', async function (event) {

            event.preventDefault();

            if (submitting || form.hidden) {

                return;
            }

            const result = updateCompletionControls();

            if (!result.valid || !form.reportValidity()) {

                return;
            }

            const confirmed = window.confirm(
                'Complete this grooming appointment for '
                + moneyFormatter.format(result.totalCents / 100)
                + '? Completed records cannot be edited.'
            );

            if (!confirmed) {

                return;
            }

            showError('');

            submitting = true;

            updateCompletionControls();

            try {

                await postJson(
                    form.dataset.completionUrl,
                    {
                        addOns: result.addOns,

                        finalPrices: result.finalPrices,

                        completionNote: result.completionNote
                    }
                );

                // Remain on the Appointments tab.

                window.history.replaceState(
                    null,
                    '',
                    '#appointments'
                );

                window.location.reload();

            } catch (error) {

                showError(
                    error.message
                    || 'Unable to complete this appointment.'
                );

                submitting = false;

                updateCompletionControls();
            }
        });

        // ==========================================
        // Appointment modal lifecycle
        // ==========================================

        modal.addEventListener(
            'hide.bs.modal',
            function (event) {

                if (submitting) {

                    event.preventDefault();
                }
            }
        );

        modal.addEventListener(
            'hidden.bs.modal',
            closeCompletionForm
        );

        updateCompletionControls();
    });
});

// ==========================================
// Grooming client directory search
// ==========================================

document.addEventListener('DOMContentLoaded', function () {

    const directory = document.querySelector(
        '[data-client-directory]'
    );

    if (!directory) {

        return;
    }

    const search = directory.querySelector(
        '[data-client-search]'
    );

    const count = directory.querySelector(
        '[data-client-result-count]'
    );

    const empty = directory.querySelector(
        '[data-client-no-results]'
    );

    function normalize(value) {

        return value.trim()
            .toLowerCase()
            .replace(/\s+/g, ' ');
    }

    // Prepare searchable client information.

    const clients = Array.from(
        directory.querySelectorAll('[data-client-card]')
    ).map(function (card) {

        return {

            card,

            searchText: Array.from(
                card.querySelectorAll(
                    '[data-client-search-text]'
                )
            )
                .map(element =>
                    normalize(element.textContent)
                )
                .join(' '),

            phoneDigits: card.querySelector(
                '[data-client-phone]'
            ).textContent.replace(/\D/g, '')
        };
    });

    // ==========================================
    // Filter matching grooming clients
    // ==========================================

    function filterClients() {

        const query = normalize(search.value);

        const words = query.split(' ')
            .filter(Boolean);

        const phoneQuery = /^[+\d\s().-]+$/.test(query)
            ? query.replace(/\D/g, '')
            : '';

        let visibleCount = 0;

        clients.forEach(function (client) {

            const matches = words.every(word =>
                client.searchText.includes(word)
            ) || (
                phoneQuery !== ''
                && client.phoneDigits.includes(phoneQuery)
            );

            client.card.hidden = !matches;

            if (matches) {

                visibleCount++;
            }
        });

        count.textContent =
            'Showing ' + visibleCount
            + ' of ' + clients.length
            + ' clients';

        empty.hidden = visibleCount !== 0;
    }

    search.addEventListener(
        'input',
        filterClients
    );

    filterClients();
});