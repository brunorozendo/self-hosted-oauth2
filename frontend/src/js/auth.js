// auth.js - The login page.
//
// The login itself happens on the backend and on Keycloak: this page only sends
// the browser to the backend, and shows an error if a previous attempt failed.

document.addEventListener('DOMContentLoaded', () => {
    const loginButton = document.getElementById('login-button');
    const errorMessage = document.getElementById('error-message');

    if (loginButton) {
        loginButton.addEventListener('click', () => {
            // A full page navigation, not a fetch: the browser has to follow the
            // redirects to Keycloak's login page and back.
            window.location.href = `${window.APP_CONFIG.backendUrl}/oauth2/authorization/keycloak`;
        });
    }

    // Errors come back as ?error=... from the backend or from dashboard.js
    const error = new URLSearchParams(window.location.search).get('error');
    if (error && errorMessage) {
        const messages = {
            session_expired: 'Your session has expired. Please sign in again.',
            token_refresh_failed: 'Could not renew your session. Please sign in again.',
            auth_failed: 'The login with Keycloak failed. Please try again.'
        };
        errorMessage.textContent = messages[error] || 'Authentication failed. Please try again.';
        errorMessage.style.display = 'block';

        const tryAgainLink = document.createElement('a');
        tryAgainLink.href = window.location.pathname;  // same page, without ?error
        tryAgainLink.textContent = ' Try again';
        errorMessage.appendChild(tryAgainLink);
    }
});
