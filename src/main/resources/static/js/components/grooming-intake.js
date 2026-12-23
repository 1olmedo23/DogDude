document.addEventListener("DOMContentLoaded", () => {

    const modal = document.getElementById("groomingIntakeModal");
    const form = document.getElementById("groomingIntakeForm");

    if (!modal || !form) {
        return;
    }

    const errorBox = document.getElementById("groomingIntakeError");

    const backButton = document.getElementById("groomingBackButton");
    const nextButton = document.getElementById("groomingNextButton");
    const submitButton = document.getElementById("groomingSubmitButton");
    const doneButton = document.getElementById("groomingDoneButton");

    const progress = document.getElementById("groomingProgress");
    const progressBar = document.getElementById("groomingProgressBar");
    const progressFill = document.getElementById("groomingProgressFill");

    const stepLabel = document.getElementById("groomingStepLabel");
    const stepCount = document.getElementById("groomingStepCount");

    const vaccineRecord =
        document.getElementById("groomingVaccineRecord");

    const removeVaccineButton =
        document.getElementById("groomingRemoveVaccineButton");

    const expirationSection =
        document.getElementById("groomingExpirationSection");

    const expirationInput =
        document.getElementById("groomingVaccineExpiration");

    const customerNote =
        document.getElementById("groomingCustomerNote");

    const noteCounter =
        document.getElementById("groomingNoteCounter");

    const clientPhone =
        document.getElementById("groomingClientPhone");

    const reviewDetails =
        document.getElementById("groomingReviewDetails");

    const successMessage =
        document.getElementById("groomingSuccessMessage");

    const estimateUrl = form.dataset.estimateUrl;
    const submitUrl = form.dataset.submitUrl;
    const vaccineUrl = form.dataset.vaccineUrl;

    const vaccineRequirementStatus =
        document.getElementById(
            "groomingVaccineRequirementStatus"
        );

    const vaccineRequiredLabel =
        document.getElementById(
            "groomingVaccineRequiredLabel"
        );

    const basePrice =
        document.getElementById("groomingBasePrice");

    const csrfHeader = form.dataset.csrfHeader;
    const csrfToken = form.dataset.csrfToken;

    const stepNames = [
        "",
        "Customer information",
        "Dog information",
        "Grooming services",
        "Vaccine record and notes",
        "Review your request"
    ];

    let currentStep = 1;
    let currentEstimate = null;
    let estimateKey = null;

    let estimateController = null;
    let estimateVersion = 0;

    let estimateLoading = false;
    let submitting = false;
    let vaccineUploadRequired = null;

    let vaccineCheckLoading = false;

    let vaccineCheckController = null;

    let vaccineCheckVersion = 0;

    const MAX_FILE_SIZE = 20 * 1024 * 1024;

    const allowedExtensions = [
        "pdf",
        "jpg",
        "jpeg",
        "png",
        "heic",
        "heif"
    ];

    const currencyFormatter = new Intl.NumberFormat(
        "en-US",
        {
            style: "currency",
            currency: "USD",
            minimumFractionDigits: 0,
            maximumFractionDigits: 2
        }
    );

    // ==========================================
    // Error handling
    // ==========================================

    function showError(message) {

        errorBox.textContent = message;
        errorBox.hidden = false;

        errorBox.scrollIntoView({
            block: "nearest",
            behavior: "auto"
        });
    }

    function clearError() {

        errorBox.textContent = "";
        errorBox.hidden = true;
    }

    function getErrorMessage(data) {

        const messages = [];

        if (data && typeof data.message === "string") {
            messages.push(data.message);
        }

        if (data && data.fieldErrors) {

            Object.values(data.fieldErrors).forEach(message => {

                if (typeof message === "string") {
                    messages.push(message);
                }
            });
        }

        return messages.length > 0
            ? messages.join(" ")
            : "Please check your request and try again.";
    }

    // ==========================================
    // Modal navigation
    // ==========================================

    function updateButtons() {

        backButton.hidden =
            currentStep === 1 || currentStep === 6;

        nextButton.hidden =
            currentStep >= 5;

        submitButton.hidden =
            currentStep !== 5;

        doneButton.hidden =
            currentStep !== 6;

        backButton.disabled = submitting;

        nextButton.disabled =
            submitting ||

            (
                currentStep === 3 &&
                (
                    estimateLoading ||
                    !currentEstimate
                )
            ) ||

            (
                currentStep === 4 &&
                (
                    vaccineCheckLoading ||
                    vaccineUploadRequired === null ||
                    !vaccineRecord.checkValidity() ||
                    !expirationInput.checkValidity()
                )
            );

        submitButton.disabled =
            submitting ||
            estimateLoading ||
            !currentEstimate;

        submitButton.textContent =
            submitting
                ? "Submitting..."
                : "Submit Request";
    }

    function showStep(step) {

        // Cancel an unfinished vaccine requirement check
// when leaving the vaccine step.

        if (currentStep === 4 && step !== 4) {

            vaccineCheckVersion++;

            if (vaccineCheckController) {

                vaccineCheckController.abort();

                vaccineCheckController = null;
            }

            vaccineCheckLoading = false;
        }

        currentStep = step;

        form.querySelectorAll("[data-grooming-step]")
            .forEach(section => {

                section.hidden =
                    Number(section.dataset.groomingStep)
                    !== currentStep;
            });

        progress.hidden = currentStep === 6;

        if (currentStep <= 5) {

            stepLabel.textContent =
                stepNames[currentStep];

            stepCount.textContent =
                `Step ${currentStep} of 5`;

            const percent = currentStep * 20;

            progressFill.style.width = `${percent}%`;

            progressBar.setAttribute(
                "aria-valuenow",
                String(percent)
            );
        }

        if (currentStep === 3) {
            refreshEstimate();
        }
        if (currentStep === 4) {

            refreshVaccineRequirement();
        }

        if (currentStep === 5) {

            renderReview();

            refreshEstimate();
        }

        updateButtons();

        const modalBody =
            modal.querySelector(".modal-body");

        modalBody.scrollTop = 0;
    }

    // ==========================================
    // Phone validation
    // ==========================================

    function validatePhone() {

        const phone = clientPhone.value.trim();

        clientPhone.setCustomValidity("");

        if (!phone) {
            return;
        }

        const validCharacters =
            /^[0-9().\s-]+$/.test(phone);

        const digits =
            phone.replace(/\D/g, "");

        if (!validCharacters || digits.length !== 10) {

            clientPhone.setCustomValidity(
                "Please enter a valid 10-digit phone number."
            );
        }
    }

    clientPhone.addEventListener("input", () => {

        clientPhone.setCustomValidity("");
    });

    // ==========================================
    // Validate the current step
    // ==========================================

    function validateStep(step, showFeedback = true) {

        if (step === 1) {
            validatePhone();
        }

        if (step === 4) {
            validateVaccineFile();
        }

        const section =
            form.querySelector(
                `[data-grooming-step="${step}"]`
            );

        const fields =
            section.querySelectorAll(
                "input, select, textarea"
            );

        for (const field of fields) {

            if (field.disabled) {
                continue;
            }

            if (!field.checkValidity()) {

                if (showFeedback) {
                    field.reportValidity();
                }

                return false;
            }
        }

        return true;
    }

    function advanceStep() {

        if (submitting || currentStep >= 5) {
            return;
        }

        clearError();

        if (!validateStep(currentStep)) {
            return;
        }

        if (currentStep === 3 &&
            (estimateLoading || !currentEstimate)) {

            return;
        }
        if (currentStep === 4 &&
            (
                vaccineCheckLoading ||
                vaccineUploadRequired === null
            )) {

            return;
        }

        showStep(currentStep + 1);
    }

    nextButton.addEventListener(
        "click",
        advanceStep
    );

    backButton.addEventListener("click", () => {

        if (currentStep > 1 && !submitting) {

            clearError();

            showStep(currentStep - 1);
        }
    });

    // ==========================================
    // Nail service selection
    // ==========================================

    const nailServices =
        form.querySelectorAll("[data-nail-service]");

    nailServices.forEach(checkbox => {

        checkbox.addEventListener("change", () => {

            if (!checkbox.checked) {
                return;
            }

            nailServices.forEach(other => {

                if (other !== checkbox) {
                    other.checked = false;
                }
            });
        });
    });

    // ==========================================
    // Pricing selections
    // ==========================================

    function getSelections() {

        const data = new FormData(form);

        return {
            weightRange: data.get("weightRange"),
            coatType: data.get("coatType"),
            addOns: data.getAll("addOns")
        };
    }

    function invalidateEstimate() {

        estimateVersion++;

        if (estimateController) {
            estimateController.abort();
            estimateController = null;
        }

        estimateLoading = false;

        currentEstimate = null;
        estimateKey = null;

        updateButtons();
    }

    form.querySelectorAll(
        '[name="weightRange"], [name="coatType"]'
    ).forEach(field => {

        field.addEventListener(
            "change",
            invalidateEstimate
        );
    });

    form.querySelectorAll('[name="addOns"]')
        .forEach(checkbox => {

            checkbox.addEventListener("change", () => {

                refreshEstimate();
            });
        });

    // ==========================================
    // Render price breakdown
    // ==========================================

    function formatPriceRange(price) {

        const minimum =
            currencyFormatter.format(price.minimum);

        const maximum =
            currencyFormatter.format(price.maximum);

        return Number(price.minimum) === Number(price.maximum)
            ? minimum
            : `${minimum} – ${maximum}`;
    }

    function renderEstimate(estimate) {
        const baseService =
            estimate.items.find(item =>
                item.serviceCode === "BASE_GROOMING"
            );

        basePrice.textContent =
            baseService
                ? formatPriceRange(baseService.price)
                : "—";

        form.querySelectorAll("[data-estimate-items]")
            .forEach(container => {

                container.replaceChildren();

                estimate.items.forEach(item => {

                    const row =
                        document.createElement("div");

                    row.className =
                        "grooming-estimate-row";

                    const name =
                        document.createElement("span");

                    name.textContent =
                        item.serviceName;

                    const price =
                        document.createElement("strong");

                    price.textContent =
                        formatPriceRange(item.price);

                    row.append(name, price);

                    container.appendChild(row);
                });
            });

        form.querySelectorAll("[data-estimate-total]")
            .forEach(element => {

                element.textContent =
                    formatPriceRange(estimate.total);
            });
    }

    function showEstimatePlaceholder(message) {
        basePrice.textContent = "—";

        form.querySelectorAll("[data-estimate-items]")
            .forEach(container => {

                container.textContent = message;
            });

        form.querySelectorAll("[data-estimate-total]")
            .forEach(element => {

                element.textContent = "—";
            });
    }

    // ==========================================
    // Retrieve estimate from the backend
    // ==========================================

    async function refreshEstimate() {

        const selections = getSelections();

        if (!selections.weightRange ||
            !selections.coatType) {

            return;
        }

        const key = JSON.stringify(selections);

        // Do not recalculate unchanged selections.

        if (currentEstimate && estimateKey === key) {

            renderEstimate(currentEstimate);

            return;
        }

        if (estimateController) {
            estimateController.abort();
        }

        const version = ++estimateVersion;

        estimateController = new AbortController();

        const signal = estimateController.signal;

        currentEstimate = null;
        estimateKey = null;
        estimateLoading = true;

        clearError();

        showEstimatePlaceholder(
            "Calculating your estimate..."
        );

        updateButtons();

        try {

            const response = await fetch(
                estimateUrl,
                {
                    method: "POST",
                    credentials: "same-origin",
                    headers: {
                        "Content-Type": "application/json",
                        "Accept": "application/json",
                        [csrfHeader]: csrfToken
                    },
                    body: JSON.stringify(selections),
                    signal
                }
            );

            const data = await response.json()
                .catch(() => null);

            // Ignore an outdated estimate response.

            if (version !== estimateVersion) {
                return;
            }

            if (!response.ok || !data ||
                !Array.isArray(data.items) ||
                !data.total) {

                throw new Error(
                    data
                        ? getErrorMessage(data)
                        : "Unable to calculate your estimate."
                );
            }

            currentEstimate = data;
            estimateKey = key;

            renderEstimate(data);

        } catch (error) {

            if (error.name === "AbortError" ||
                version !== estimateVersion) {

                return;
            }

            showError(error.message);

            showEstimatePlaceholder(
                "Estimate unavailable. Try changing a selection."
            );

        } finally {

            if (version === estimateVersion) {

                estimateLoading = false;
                estimateController = null;

                updateButtons();
            }
        }
    }

    // ==========================================
// Check vaccine upload requirements
// ==========================================

    async function refreshVaccineRequirement() {

        if (vaccineCheckController) {

            vaccineCheckController.abort();
        }

        const version = ++vaccineCheckVersion;

        vaccineCheckController =
            new AbortController();

        const signal =
            vaccineCheckController.signal;

        vaccineUploadRequired = null;

        vaccineCheckLoading = true;

        vaccineRequirementStatus.className =
            "grooming-vaccine-status grooming-vaccine-status--checking mb-3";

        vaccineRequirementStatus.textContent =
            "Checking vaccine record requirements...";

        clearError();

        validateVaccineFile();

        updateButtons();

        const data = new FormData(form);

        const payload = {

            ...getSelections(),

            clientName:
                data.get("clientName"),

            clientEmail:
                data.get("clientEmail"),

            clientPhone:
                data.get("clientPhone"),

            dogName:
                data.get("dogName")
        };

        try {

            const response = await fetch(
                vaccineUrl,
                {
                    method: "POST",

                    credentials: "same-origin",

                    headers: {
                        "Content-Type": "application/json",
                        "Accept": "application/json",
                        [csrfHeader]: csrfToken
                    },

                    body: JSON.stringify(payload),

                    signal
                }
            );

            const result = await response.json()
                .catch(() => null);

            if (version !== vaccineCheckVersion ||
                currentStep !== 4) {

                return;
            }

            if (!response.ok ||
                !result ||
                typeof result.uploadRequired !== "boolean") {

                throw new Error(
                    result
                        ? getErrorMessage(result)
                        : "Unable to check vaccine record requirements."
                );
            }

            vaccineUploadRequired =
                result.uploadRequired;

            if (vaccineUploadRequired) {

                vaccineRequirementStatus.className =
                    "grooming-vaccine-status grooming-vaccine-status--required mb-3";

                vaccineRequirementStatus.textContent =
                    "A current vaccine record is required. "
                    + "Please upload your dog's vaccine record to continue.";

            } else {

                vaccineRequirementStatus.className =
                    "grooming-vaccine-status grooming-vaccine-status--optional mb-3";

                vaccineRequirementStatus.textContent =
                    "No new vaccine record is required. "
                    + "You may continue or optionally upload an updated record.";
            }

        } catch (error) {

            if (error.name === "AbortError" ||
                version !== vaccineCheckVersion) {

                return;
            }

            vaccineUploadRequired = null;

            vaccineRequirementStatus.className =
                "grooming-vaccine-status grooming-vaccine-status--error mb-3";

            vaccineRequirementStatus.textContent =
                "We could not check your vaccine record requirements. "
                + "Please go back and continue to this step again.";

        } finally {

            if (version === vaccineCheckVersion) {

                vaccineCheckLoading = false;

                vaccineCheckController = null;

                validateVaccineFile();

                updateButtons();
            }
        }
    }

    // ==========================================
    // Vaccine record
    // ==========================================

    function businessDate() {

        const parts = new Intl.DateTimeFormat(
            "en-US",
            {
                timeZone: "America/Los_Angeles",
                year: "numeric",
                month: "2-digit",
                day: "2-digit"
            }
        ).formatToParts(new Date());

        const values = {};

        parts.forEach(part => {
            values[part.type] = part.value;
        });

        return `${values.year}-${values.month}-${values.day}`;
    }

    function validateVaccineFile() {

        const file = vaccineRecord.files[0];

        vaccineRecord.setCustomValidity("");

        const hasFile = Boolean(file);
        removeVaccineButton.hidden = !hasFile;
        vaccineRecord.required =
            vaccineUploadRequired === true;

        vaccineRequiredLabel.hidden =
            vaccineUploadRequired !== true;

        expirationSection.hidden = !hasFile;

        expirationInput.disabled = !hasFile;
        expirationInput.required = hasFile;

        expirationInput.min = businessDate();

        if (!file) {

            expirationInput.value = "";

            return;
        }

        const extension = file.name
            .split(".")
            .pop()
            .toLowerCase();

        if (!allowedExtensions.includes(extension)) {

            vaccineRecord.setCustomValidity(
                "Please select a PDF, JPEG, PNG, HEIC, or HEIF file."
            );

            return;
        }

        if (file.size === 0) {

            vaccineRecord.setCustomValidity(
                "The selected vaccine record is empty."
            );

            return;
        }

        if (file.size > MAX_FILE_SIZE) {

            vaccineRecord.setCustomValidity(
                "The vaccine record must not exceed 20 MB."
            );
        }
    }

    removeVaccineButton.addEventListener("click", () => {

        vaccineRecord.value = "";

        expirationInput.value = "";

        clearError();

        validateVaccineFile();

        updateButtons();
    });

    vaccineRecord.addEventListener("change", () => {

        clearError();

        validateVaccineFile();

        if (!vaccineRecord.checkValidity()) {

            vaccineRecord.reportValidity();
        }

        updateButtons();
    });

    expirationInput.addEventListener("input", () => {

        validateVaccineFile();

        updateButtons();
    });

    expirationInput.addEventListener("change", () => {

        validateVaccineFile();

        updateButtons();
    });

    // ==========================================
    // Notes character count
    // ==========================================

    customerNote.addEventListener("input", () => {

        noteCounter.textContent =
            `${customerNote.value.length}/250 characters`;
    });

    // ==========================================
    // Review request
    // ==========================================

    function renderReview() {

        const data = new FormData(form);

        const weightSelect =
            document.getElementById("groomingWeightRange");

        const weightLabel =
            weightSelect.selectedOptions[0]?.textContent
            || "";

        const coatInput =
            form.querySelector(
                '[name="coatType"]:checked'
            );

        const coatLabel =
            coatInput?.closest("label")
                ?.querySelector("span")
                ?.textContent
            || "";

        const entries = [
            ["Customer", data.get("clientName")],
            ["Email", data.get("clientEmail")],
            ["Phone", data.get("clientPhone")],
            ["Dog name", data.get("dogName")],
            ["Weight range", weightLabel],
            ["Coat type", coatLabel],
            [
                "Muzzle required",
                data.get("muzzleRequired") ? "Yes" : "No"
            ],
            [
                "Vaccine record",
                vaccineRecord.files[0]?.name
                || "No new record uploaded"
            ]
        ];

        if (vaccineRecord.files[0]) {

            entries.push([
                "Vaccine expiration",
                expirationInput.value
            ]);
        }

        if (customerNote.value.trim()) {

            entries.push([
                "Additional notes",
                customerNote.value.trim()
            ]);
        }

        reviewDetails.replaceChildren();

        entries.forEach(([label, value]) => {

            const title = document.createElement("dt");
            const description = document.createElement("dd");

            title.textContent = label;
            description.textContent = value || "—";

            reviewDetails.append(title, description);
        });
    }

    // ==========================================
    // Submit grooming request
    // ==========================================

    form.addEventListener("submit", async event => {

        event.preventDefault();

        if (submitting || currentStep === 6) {
            return;
        }

        if (currentStep < 5) {

            advanceStep();

            return;
        }

        clearError();

        // Verify every previous step.

        for (let step = 1; step <= 4; step++) {

            if (!validateStep(step, false)) {

                showStep(step);
                validateStep(step);

                return;
            }
        }

        if (estimateLoading || !currentEstimate) {

            showError(
                "Please wait until your estimate is available."
            );

            return;
        }

        const payload = new FormData(form);

        // CSRF is supplied through the request header.

        payload.delete("_csrf");

        // Do not send an empty file part.

        if (!vaccineRecord.files[0]) {

            payload.delete("vaccineRecord");
            payload.delete("vaccineExpirationDate");
        }

        // Prevent repeated submissions while processing.

        submitting = true;

        updateButtons();

        try {

            const response = await fetch(
                submitUrl,
                {
                    method: "POST",
                    credentials: "same-origin",
                    headers: {
                        "Accept": "application/json",
                        [csrfHeader]: csrfToken
                    },
                    body: payload
                }
            );

            const data = await response.json()
                .catch(() => null);

            if (!response.ok) {

                if (response.status === 413) {

                    throw new Error(
                        "The uploaded vaccine record is too large."
                    );
                }

                if (data && response.status < 500) {

                    throw new Error(
                        getErrorMessage(data)
                    );
                }

                throw new Error(
                    "We could not confirm your request. "
                    + "Please contact us before submitting again."
                );
            }

            if (!data || !data.estimate ||
                response.status !== 201) {

                throw new Error(
                    "We could not confirm your request. "
                    + "Please contact us before submitting again."
                );
            }

            // Use the estimate recalculated during submission.

            currentEstimate = data.estimate;

            renderEstimate(data.estimate);

            successMessage.textContent =
                data.message;

            showStep(6);

        } catch (error) {

            const message = error instanceof TypeError
                ? "Connection interrupted. Please contact us "
                + "to confirm your request before submitting again."
                : error.message;

            showError(message);

        } finally {

            submitting = false;

            updateButtons();
        }
    });

    // ==========================================
    // Prevent closing while submitting
    // ==========================================

    modal.addEventListener("hide.bs.modal", event => {

        if (submitting) {
            event.preventDefault();
        }
    });

    // ==========================================
    // Reset modal when closed
    // ==========================================

    modal.addEventListener("hidden.bs.modal", () => {

        form.reset();
        removeVaccineButton.hidden = true;
        vaccineCheckVersion++;

        if (vaccineCheckController) {

            vaccineCheckController.abort();

            vaccineCheckController = null;
        }

        vaccineUploadRequired = null;

        vaccineCheckLoading = false;

        vaccineRecord.required = false;

        vaccineRequiredLabel.hidden = true;

        vaccineRequirementStatus.className =
            "grooming-vaccine-status grooming-vaccine-status--checking mb-3";

        vaccineRequirementStatus.textContent =
            "Checking vaccine record requirements...";

        invalidateEstimate();

        form.querySelectorAll(
            "input, select, textarea"
        ).forEach(field => {

            field.setCustomValidity("");
        });

        clearError();

        expirationSection.hidden = true;

        expirationInput.disabled = true;
        expirationInput.required = false;

        noteCounter.textContent =
            "0/250 characters";

        reviewDetails.replaceChildren();

        successMessage.textContent = "";

        showEstimatePlaceholder("");

        showStep(1);
    });

    showStep(1);
});