/**
 * The environment of a unit test whose modules are compiled as for a browser, so that the effects of Svelte run (elsewhere they are
 * compiled for the server, which never runs one). No document is made: a test gives the page the little it reads of it.
 */
export default {
	name: 'client',
	viteEnvironment: 'client',
	setup: () => ({ teardown() {} })
};
