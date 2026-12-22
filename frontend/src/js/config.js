// config.js - Where the backend lives.
//
// Frontend and backend are separate sites (different ports), so the frontend
// calls the backend by its full URL, with credentials: 'include' so the browser
// sends the backend's cookies along.
window.APP_CONFIG = {
    backendUrl: 'https://local.backend.brunorozendo.dev:9103'
};
