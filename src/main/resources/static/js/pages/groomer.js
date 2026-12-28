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
// Groomer service adjustment previews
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

    function formatPrice(price) {

        const minimum = moneyFormatter.format(
            price.minimum
        );

        const maximum = moneyFormatter.format(
            price.maximum
        );

        return Number(price.minimum) === Number(price.maximum)
            ? minimum
            : `${minimum} – ${maximum}`;
    }

    document.querySelectorAll(
        '[data-service-adjustment]'
    ).forEach(function (editor) {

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

        const modal = editor.closest(
            '.groomer-request-modal'
        );

        const originalChoices = new Set(
            choices
                .filter(choice => choice.checked)
                .map(choice => choice.value)
        );

        let activeRequest = null;

        // ==========================================
        // Restore original selected services
        // ==========================================

        function restoreOriginalChoices() {

            choices.forEach(function (choice) {

                choice.checked = originalChoices.has(
                    choice.value
                );

            });

        }

        // ==========================================
        // Cancel an outstanding estimate request
        // ==========================================

        function cancelEstimate() {

            if (activeRequest) {

                activeRequest.abort();

                activeRequest = null;

            }

        }

        // ==========================================
        // Display updated service breakdown
        // ==========================================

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

            total.textContent = formatPrice(
                estimate.total
            );

        }

        // ==========================================
        // Request updated estimate from server
        // ==========================================

        async function refreshEstimate() {

            cancelEstimate();

            const addOns = choices
                .filter(choice => choice.checked)
                .map(choice => choice.value);

            itemsContainer.replaceChildren();

            total.textContent = '—';

            status.classList.remove('text-danger');

            status.textContent = 'Calculating estimate…';

            if (!csrfToken || !csrfHeader) {

                status.classList.add('text-danger');

                status.textContent =
                    'Your session may have expired. '
                    + 'Please refresh the page.';

                return;

            }

            const controller = new AbortController();

            activeRequest = controller;

            try {

                const response = await fetch(
                    editor.dataset.estimateUrl,
                    {
                        method: 'POST',

                        credentials: 'same-origin',

                        headers: {
                            'Content-Type': 'application/json',
                            'Accept': 'application/json',
                            [csrfHeader]: csrfToken
                        },

                        body: JSON.stringify({
                            addOns: addOns
                        }),

                        signal: controller.signal
                    }
                );

                const contentType =
                    response.headers.get('content-type')
                    || '';

                if (
                    response.redirected
                    || !contentType.includes('application/json')
                ) {

                    throw new Error(
                        'Unable to calculate the estimate. '
                        + 'Please refresh the page.'
                    );

                }

                const result = await response.json();

                // Ignore outdated responses.

                if (
                    controller.signal.aborted
                    || activeRequest !== controller
                ) {

                    return;

                }

                if (!response.ok) {

                    throw new Error(
                        result.message
                        || 'Unable to calculate the estimate.'
                    );

                }

                renderEstimate(result);

                status.textContent = '';

            } catch (error) {

                if (
                    error.name === 'AbortError'
                    || activeRequest !== controller
                ) {

                    return;

                }

                status.classList.add('text-danger');

                status.textContent =
                    error.message
                    || 'Unable to calculate the estimate.';

                total.textContent = '—';

            } finally {

                if (activeRequest === controller) {

                    activeRequest = null;

                }

            }

        }

        // ==========================================
        // Close and discard unsaved adjustments
        // ==========================================

        function closeAdjustment() {

            cancelEstimate();

            restoreOriginalChoices();

            panel.hidden = true;

            toggle.textContent = 'Adjust Services';

            toggle.setAttribute('aria-expanded', 'false');

            itemsContainer.replaceChildren();

            status.textContent = '';

            status.classList.remove('text-danger');

            total.textContent = '—';

        }

        // ==========================================
        // Expand adjustment interface
        // ==========================================

        toggle.addEventListener('click', function () {

            if (!panel.hidden) {

                closeAdjustment();

                return;

            }

            panel.hidden = false;

            toggle.textContent = 'Cancel Adjustments';

            toggle.setAttribute('aria-expanded', 'true');

            refreshEstimate();

        });

        // ==========================================
        // Update selected services
        // ==========================================

        choices.forEach(function (choice) {

            choice.addEventListener('change', function () {

                // Only one nail service is permitted.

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

                refreshEstimate();

            });

        });

        // ==========================================
        // Restore customer selection
        // ==========================================

        resetButton.addEventListener('click', function () {

            restoreOriginalChoices();

            refreshEstimate();

        });

        // ==========================================
        // Reset when closing request details
        // ==========================================

        if (modal) {

            modal.addEventListener(
                'hidden.bs.modal',
                closeAdjustment
            );

        }

    });

});