<script lang="ts">
	// The gases of the stranded sargassum (Madininair) commune by commune: a dot per sensor in the colour of its level, the highest
	// level and value of the commune, the sites from "medium" named. With `radiusKm`, the communes near a place with their distance
	// (the detail of a place's official card); without, every commune of the bulletin (the map's panel).
	import type { Lang } from '#lib/i18n.js';
	import SargassumScale from '#lib/components/SargassumScale.svelte';
	import {
		bulletinOfDay,
		highestOf,
		levelLabel,
		ppmShown,
		sargassumColour,
		sargassumText,
		SARGASSUM_NAMED_FROM,
		type CommuneNear,
		type SargassumResponse
	} from '#lib/sargassum.js';

	let {
		lang,
		value,
		communes,
		radiusKm = null,
		km,
		heading = true
	}: {
		lang: Lang;
		value: SargassumResponse;
		communes: CommuneNear[];
		radiusKm?: number | null;
		km?: (v: number) => string;
		heading?: boolean;
	} = $props();
	const top = $derived(highestOf(communes) ?? value.highestLevel);
</script>

<section class="sargassum" data-testid="sargassum-panel">
	{#if heading}
		<h3>{sargassumText(lang, 'title')}</h3>
		<p class="muted small">{sargassumText(lang, 'subtitle', { ofDay: bulletinOfDay(lang, value.date) })}</p>
	{/if}
	{#if communes.length}
		<ul>
			{#each communes as c (c.code)}
				{@const strong = (c.level ?? 0) >= SARGASSUM_NAMED_FROM}
				{@const shown = ppmShown(lang, c.top)}
				<li>
					<div class="line">
						<strong class="name">{c.name}</strong>
						{#if c.km != null && km}<span class="muted km">{km(c.km)}</span>{/if}
						<!-- An unknown level or figure is left out with its unit. -->
						{#if c.level}<span
								class="level"
								class:strong
								style:color={strong ? sargassumColour(c.level) : null}>{levelLabel(lang, c.level)}</span
							>{/if}
						{#if shown}<span class="ppm">{shown} ppm</span>{/if}
					</div>
					<div class="line">
						<span class="dots">
							{#each c.sites as s (s.id)}<i style:background={sargassumColour(s.level)} title={s.name}
								></i>{/each}
						</span>
						{#if c.sites.some((s) => (s.level ?? 0) >= SARGASSUM_NAMED_FROM)}
							<span class="muted sites"
								>{c.sites
									.filter((s) => (s.level ?? 0) >= SARGASSUM_NAMED_FROM)
									.map((s) => s.name)
									.join(', ')}</span
							>
						{/if}
					</div>
				</li>
			{/each}
		</ul>
		<SargassumScale {lang} level={top} />
	{:else if radiusKm != null}
		<p class="muted small">{sargassumText(lang, 'none', { km: radiusKm })}</p>
	{/if}
	<p class="muted small">{sargassumText(lang, 'note')} {sargassumText(lang, 'centres')}</p>
</section>

<style>
	.sargassum {
		display: flex;
		flex-direction: column;
		gap: 6px;
		margin-top: 10px;
		padding-top: 10px;
		border-top: 1px solid var(--line);
	}
	h3 {
		margin: 0;
		font-size: 16px;
	}
	p {
		margin: 0;
	}
	ul {
		margin: 0;
		padding: 0;
		list-style: none;
		font-size: 14px;
	}
	li {
		padding: 6px 0;
		border-top: 1px solid var(--line);
	}
	.line {
		display: flex;
		align-items: baseline;
		gap: 8px;
	}
	.line + .line {
		align-items: center;
		margin-top: 3px;
	}
	.name {
		font-weight: 600;
	}
	.km {
		font-size: 13px;
	}
	.level {
		margin-left: auto;
		white-space: nowrap;
	}
	.level.strong {
		font-weight: 700;
	}
	.ppm {
		min-width: 78px;
		text-align: right;
		white-space: nowrap;
		font-family: var(--font-data);
		font-size: 13px;
	}
	.dots {
		display: inline-flex;
		gap: 3px;
	}
	.dots i {
		display: block;
		width: 9px;
		height: 9px;
		border-radius: 50%;
	}
	.sites {
		font-size: 12px;
	}
</style>
