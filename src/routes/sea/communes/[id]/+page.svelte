<script lang="ts">
	import CommuneBeaches from './CommuneBeaches.svelte';

	let { data } = $props();
</script>

<!-- Another commune is another page: its map, its card and its place in the page start anew. -->
{#key data.commune.id}<CommuneBeaches {data} />{/key}
