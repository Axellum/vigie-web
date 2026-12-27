import { describe, expect, it } from 'vitest';
import { inSentence } from './langRules';

describe('a name inside a sentence', () => {
	it('is in small letters, but for a German noun', () => {
		expect(inSentence('en', 'Wind')).toBe('wind');
		expect(inSentence('fr', 'Houle')).toBe('houle');
		expect(inSentence('nl', 'Deining')).toBe('deining');
		expect(inSentence('de', 'Dünung')).toBe('Dünung');
	});
});
