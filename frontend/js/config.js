// Configuración central del frontend (único archivo donde se configura la URL del backend).
// En producción (Vercel), cambia API_BASE_URL por la URL HTTPS de tu túnel fijo (Tailscale Funnel o ngrok).
window.TERRANOVA_CONFIG = {
    API_BASE_URL: 'https://terranova-production-c3e4f16e.up.railway.app'
};