// Whether a post's panel highlights the places its assessment rests on (ui-design.md, "Cytat w treści"): the choice of
// the box "Podświetl fragmenty, na których oparto ocenę", kept in the module, not in the panel, so it lasts while the
// app runs — across posts, the panel closed and opened again — and a reload starts with it on. Not stored anywhere.
import { ref } from 'vue'

/** On until the reader unchecks the box; back on after a reload. */
export const quoteHighlight = ref(true)
