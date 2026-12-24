/**
 * Player portal API client (`/api/`).
 * Uses game account sessions separate from the secret-scoped admin API.
 */
export class PortalApiError extends Error {
    constructor(message, status) {
        super(message);
        this.status = status;
    }
}

export class PortalApi {
    /** @type {{username: string, gameMaster: boolean, csrf: string, expires: number, adminUrl?: string}|null} */
    session = null;

    async request(route, values = {}, write = false, signal) {
        const first = await this.send(route, values, write, signal);
        const data = await first.json();
        if (first.ok) return data;
        if (first.status === 403 && write && this.session && route !== 'password') {
            try {
                await this.restore();
            } catch {
                /* Report the refusal below either way. */
            }
            const retry = await this.send(route, values, write, signal);
            const retried = await retry.json();
            if (retry.ok) return retried;
            throw new PortalApiError(retried.error || 'Request failed', retry.status);
        }
        throw new PortalApiError(data.error || 'Request failed', first.status);
    }

    async send(route, values = {}, write = false, signal) {
        const params = new URLSearchParams(
            Object.entries(values).map(([k, v]) => [k, String(v)])
        );
        return fetch('/api/' + route + (write || !params.size ? '' : '?' + params), {
            method: write ? 'POST' : 'GET',
            credentials: 'same-origin',
            signal,
            headers: write
                ? {
                      'Content-Type': 'application/x-www-form-urlencoded;charset=UTF-8',
                      'X-CSRF-Token': this.session?.csrf || ''
                  }
                : {},
            body: write ? params : undefined
        });
    }

    async restore() {
        const response = await this.send('session');
        if (!response.ok) return (this.session = null);
        return (this.session = await response.json());
    }

    async login(username, password) {
        this.session = await this.request('login', { username, password }, true);
        return this.session;
    }

    async register(username, password, passwordConfirmation) {
        this.session = await this.request(
            'register',
            { username, password, passwordConfirmation },
            true
        );
        return this.session;
    }

    async logout() {
        if (this.session) {
            try {
                await this.request('logout', {}, true);
            } catch {
                /* Session may already be gone. */
            }
        }
        this.session = null;
    }

    async changePassword(currentPassword, password, passwordConfirmation) {
        this.session = await this.request(
            'password',
            { currentPassword, password, passwordConfirmation },
            true
        );
        return this.session;
    }

    async characters(signal) {
        return this.request('characters', {}, false, signal);
    }

    async character(name, signal) {
        return this.request('character', { name }, false, signal);
    }

    async deleteCharacter(name, nameConfirmation) {
        const result = await this.request('character-delete', { name, nameConfirmation }, true);
        if (result?.session) this.session = result.session;
        return result;
    }
}

export const portalApi = new PortalApi();
