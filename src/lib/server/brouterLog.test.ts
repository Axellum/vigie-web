// deploy/routing/brouter/log.sed is what the output of BRouter goes through before the log of its container: no stop of a
// route, no address of who asks. The lines are those of BRouter 1.7.10 (RouteServer.java); the CI also runs the real image.
import { execFileSync } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const DIR = join(import.meta.dirname, '..', '..', '..', 'deploy', 'routing', 'brouter');
const FILTER = join(DIR, 'log.sed').replaceAll('\\', '/');

const logged = (...lines: string[]): string[] =>
	execFileSync('bash', ['-c', `sed -E -f '${FILTER}'`], { input: lines.join('\n') + '\n', encoding: 'utf-8' })
		.trimEnd()
		.split('\n');

const AT = '2026-01-02T08:09:10.123Z';
// Made up, with the five decimals the site sends.
const [LON, LAT] = ['1.11111', '44.44444'];
const STOPS = `${LON},${LAT}%7C${LAT},${LON}`;

describe('the log of BRouter', () => {
	it('keeps the time, the duration and the profile of a request, and nothing of where', () => {
		expect(
			logged(
				`${AT} new ip=/192.0.2.4 ms=812 -> GET /brouter?lonlats=${STOPS}&profile=fastbike&alternativeidx=0&format=geojson HTTP/1.1`,
				`${AT}   1 ip=/192.0.2.4 ms=9 -> GET /brouter?lonlats=-${LON}%2C-${LAT}%7C${LON}%2C${LAT}&profile=hiking-mountain&alternativeidx=0&format=geojson HTTP/1.1`,
				`${AT}   2 ip=203.0.113.7, 198.51.100.2 ms=30 -> GET /brouter?profile=trekking&nogos=2.3,48.8,50&lonlats=2.3,48.8|2,48 HTTP/1.1`
			)
		).toEqual([
			`${AT} new ms=812 -> profile=fastbike`,
			`${AT}   1 ms=9 -> profile=hiking-mountain`,
			`${AT}   2 ms=30 -> profile=trekking`
		]);
	});

	it('keeps nothing of a request it does not know, wherever the position is', () => {
		expect(
			logged(
				`${AT} new ip=/192.0.2.4 ms=1 -> GET /${LAT}/${LON} HTTP/1.1`,
				`${AT} new ip=/192.0.2.4 ms=1 -> GET /brouter?lonlats=${STOPS} HTTP/1.1`,
				`${AT} new ip=/192.0.2.4 ms=1 -> GET /brouter?profile=${LAT}&lonlats=${STOPS} HTTP/1.1`,
				`${AT} new ip=/192.0.2.4 ms=1 -> GET /brouter?profile=x${LAT} HTTP/1.1`,
				`${AT} new ip=/192.0.2.4 ms=1 -> GET /brouter?profile=fastbike ms=${LAT} HTTP/1.1`,
				`${AT} new ip=null ms=1 -> null`
			)
		).toEqual([
			`${AT} new ms=1 -> no profile`,
			`${AT} new ms=1 -> no profile`,
			`${AT} new ms=1 -> no profile`,
			`${AT} new ms=1 -> profile=x`,
			`${AT} new ms=1 -> profile=fastbike`,
			`${AT} new ms=1 -> no profile`
		]);
	});

	it('keeps the kind of a fault and where it is in the code, not its words, which may quote a stop', () => {
		const at = '\tat btools.router.RoutingParamCollector.readPosition(RoutingParamCollector.java:90)';
		expect(
			logged(
				`RouteServer got exception (will continue): java.lang.NumberFormatException: For input string: "${LAT}x"`,
				`java.lang.NumberFormatException: For input string: "${LAT}x"`,
				at,
				`Caused by: java.lang.IllegalArgumentException: ${LON},${LAT}`,
				'\t... 3 more'
			)
		).toEqual([
			'RouteServer got exception (will continue): java.lang.NumberFormatException',
			'java.lang.NumberFormatException',
			at,
			'Caused by: java.lang.IllegalArgumentException',
			'\t... 3 more'
		]);
	});

	it('leaves the lines without a position as they are, and hides one in a line it does not know', () => {
		const plain = [
			'BRouter 1.7.10',
			`${AT} contention! ms waited 2001`,
			`${AT} contention! ms killed 2001`,
			'Exception in thread "main" java.net.BindException: Address in use'
		];
		expect(logged(...plain)).toEqual(plain);
		expect(logged(`from ${LON},-${LAT} to 44.4`, `1%2E11111%2C${LAT}`, 'ilon=181111110')).toEqual([
			'from *,* to *',
			'*%2C*',
			'ilon=*'
		]);
	});

	it('is what the image runs BRouter through, faults included', () => {
		const start = readFileSync(join(DIR, 'start.sh'), 'utf-8');
		expect(start).toContain('sed -u -E -f "$home/log.sed" <"$pipe" &');
		expect(start).toMatch(/\njava [^\n]*(\\\n[^\n]*)*>"\$pipe" 2>&1 &\n/);
		const image = readFileSync(join(DIR, 'Containerfile'), 'utf-8');
		expect(image).toContain('ENTRYPOINT ["sh", "/opt/brouter/start.sh"]');
	});
});
