# Review fixes — stream-and-inspector

Odłożone z przeglądu implementacji (`reviews/impl-review.md`).

## F8 (c) — `SidePanel` zakłada jeden panel naraz (warunek wstępny S-58)

- **Gdzie**: `szczur-radar-web/src/components/SidePanel.vue` (`onMounted` / `onBeforeUnmount`, `onDocumentKeydown`).
- **Stan dziś**: każdy nie-`inline` `SidePanel` ustawia `#app[inert]` i `body.style.overflow = 'hidden'`, a przy odmontowaniu przywraca je bez warunku. Każdy też słucha Escape na `document`. Działa, bo w S-51 jest tylko panel posta, a `RouterView` używa ponownie tego samego `PostPanel` przy zmianie id.
- **Ryzyko w S-58**: karta celu otwarta nad panelem posta to drugi `SidePanel`. Zamknięcie wewnętrznego odblokuje stronę (`inert` i przewijanie) pod zewnętrznym. Jeden Escape zamknie oba. Pierwszy panel (w `body`, poza `#app`) nie jest `inert` pod drugim.
- **Do decyzji w planie S-58**: licznik otwartych paneli (moduł `SidePanel`: blokada przy pierwszym, zdjęcie przy ostatnim) albo stos paneli, w którym tylko najwyższy słucha Escape i Tab, a niższe są `inert`. Do tego test Vitest dwóch paneli i przypadek E2E.
- **Dlaczego nie w S-51**: z jednym panelem licznik niczego nie zmienia, a kształt (stos czy zastąpienie panelu) zależy od projektu karty celu (`ui-design.md`, „Panel boczny”, `#c-karta-celu`).
