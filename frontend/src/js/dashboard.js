// dashboard.js - The page you land on after login.
//
// It never sees a token: the cookies are HttpOnly. It asks the backend who the
// user is, counts down to the access token's expiry, renews the session, and
// logs out.

let countdownInterval = null;

document.addEventListener('DOMContentLoaded', () => {
    fetchUserInfo();
    document.getElementById('refresh-button').addEventListener('click', refreshSession);
    document.getElementById('logout-button').addEventListener('click', logout);
});

// GET /api/auth/user: the browser attaches the AUTH_TOKEN cookie.
async function fetchUserInfo() {
    try {
        const response = await fetch(`${window.APP_CONFIG.backendUrl}/api/auth/user`, {
            credentials: 'include'  // send the backend's cookies (cross-origin)
        });

        if (response.status === 401) {
            // No valid access token: back to the login page.
            window.location.href = '/?error=session_expired';
            return;
        }
        if (!response.ok) {
            throw new Error(`HTTP ${response.status}`);
        }

        const user = await response.json();
        document.getElementById('user-name').textContent = user.name || 'Unknown User';
        document.getElementById('user-email').textContent = user.email || 'unknown@example.com';
        document.getElementById('user-avatar').src = user.picture || '/assets/default-avatar.svg';
        startCountdown(user.expiresAt);
    } catch (error) {
        console.error('Error fetching user info:', error);
        document.getElementById('user-name').textContent = 'Error loading profile';
        document.getElementById('user-email').textContent = 'Is the backend running? See the README.';
    }
}

// Counts down to the access token's expiry, then renews the session.
function startCountdown(expiresAt) {
    const countdownElement = document.getElementById('countdown');
    if (countdownInterval) {
        clearInterval(countdownInterval);
    }

    function update() {
        const remaining = expiresAt - Date.now();
        if (remaining <= 0) {
            countdownElement.textContent = 'Expired (refreshing...)';
            clearInterval(countdownInterval);
            refreshSession();
            return;
        }
        const seconds = Math.floor(remaining / 1000);
        countdownElement.textContent = `${Math.floor(seconds / 60)}:${(seconds % 60).toString().padStart(2, '0')}`;
    }

    update();
    countdownInterval = setInterval(update, 1000);
}

// POST /api/auth/session/refresh: the browser attaches the REFRESH_TOKEN cookie
// (its Path is /api/auth/session). The backend answers with new cookies; we only
// get the new expiry time.
async function refreshSession() {
    const refreshButton = document.getElementById('refresh-button');
    try {
        refreshButton.disabled = true;
        refreshButton.textContent = 'Refreshing...';

        const response = await fetch(`${window.APP_CONFIG.backendUrl}/api/auth/session/refresh`, {
            method: 'POST',
            credentials: 'include'
        });

        if (response.status === 401) {
            // No valid refresh token (expired, logged out): sign in again.
            window.location.href = '/?error=session_expired';
            return;
        }
        if (!response.ok) {
            throw new Error(`HTTP ${response.status}`);
        }

        const data = await response.json();
        startCountdown(data.expiresAt);
    } catch (error) {
        console.error('Session refresh failed:', error);
        window.location.href = '/?error=token_refresh_failed';
    } finally {
        refreshButton.disabled = false;
        refreshButton.textContent = 'Refresh Now';
    }
}

// POST /api/auth/logout: the backend expires both cookies.
async function logout() {
    try {
        await fetch(`${window.APP_CONFIG.backendUrl}/api/auth/logout`, {
            method: 'POST',
            credentials: 'include'
        });
    } catch (error) {
        console.error('Logout request failed:', error);
    }
    window.location.href = '/';
}
