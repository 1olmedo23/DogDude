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