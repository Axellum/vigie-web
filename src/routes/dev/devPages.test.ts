import { beforeEach, describe, expect, it, vi } from 'vitest';

const env = vi.hoisted(() => ({ dev: false, pages: undefined as string | undefined }));
vi.mock('$app/env', () => ({
	get dev() {
		return env.dev;
	}
}));
vi.mock('$app/env/private', () => ({
	get VIGIE_DEV_PAGES() {
		return env.pages;
	}
}));

import { load } from './+layout.server';

const open = () => load({} as Parameters<typeof load>[0]);

describe('the trial pages', () => {
	beforeEach(() => {
		env.dev = false;
		env.pages = undefined;
	});

	it('answer 404 on a public site', () => {
		expect(open).toThrow(expect.objectContaining({ status: 404 }));
	});

	it('answer in development, and where the setting asks for them', () => {
		env.dev = true;
		expect(open).not.toThrow();
		env.dev = false;
		env.pages = '1';
		expect(open).not.toThrow();
	});
});
