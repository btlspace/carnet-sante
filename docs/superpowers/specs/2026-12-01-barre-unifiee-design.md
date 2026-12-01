# Single top bar with built-in search: design

Date: 2026-12-01. Asked by Sam: « lorsqu'on navigue sur une page un espèce de sous shell apparaît avec le nom de la page et le bouton retour. Ça prend trop de place. À migrer sur un seul shell propre. Pareil avec le champ de recherche. À mettre dans le shell. On fait un truc moderne. »

Mockup: project files `barre-unifiee/apercu-barre-unifiee.png`.

## Intent

The shell bar (profile + lock) is always shown, and each opened page stacks a second bar under it (`SubHeader`: back, title, subtitle, actions). The search page stacks three levels (profile, « Rechercher » title, text field). The content loses 60 to 120 dp. There must be one bar, whose content follows where the user is.

## Goals

- One bar of standard height on every screen of the shell.
- **Tab home** (Carnet, Mesures, Journal): name and age of the profile on the left (text, opens the profile sheet), then search icon, lock, and the profile avatar.
- The profile avatar is always the rightmost item of the bar, on a tab home and on an opened page alike (Sam, 2026-12-01: « le badge profil passe tantôt à gauche tantôt à droite, peut-être le laisser toujours au même endroit »). It is absent only in search and when there is no profile.
- **Opened page**: back arrow, title and subtitle, the page's actions, then the same avatar, at the same place.
- **Search**: the bar itself is the text field (back arrow, field, clear button), keyboard open at once, category chips right below.
- The system back button keeps doing what it does today on every page.

## Non-goals

- Full-screen dialogs (`FullScreenDialog`: details, forms, imports) keep their own bar: they already have only one.
- What the search looks in does not change: the records of the current profile (not measures, not journal notes).
- No navigation library, no change to the bottom bar.

## Anti-goals

- A page whose title or back arrow disappears, or shows the title of the page it came from.
- A bar that keeps the previous page's actions after going back.

## Constraints

- Android Compose Material 3, BOM 2025.04.01, no new dependency.
- The work starts from PR #7's branch, which moves the tabs to three and adds a `SubHeader` call for the Dossiers page. PR #6 adds another one (`DirectoryScreen`). The call sites must keep compiling and behave correctly without being edited.
- UI strings in French, code and comments in English.
- No Android build in the cloud session: verification is the GitHub CI (unit tests, lint, emulator tests).

## Approaches

1. **`SubHeader` registers itself in the shell bar (chosen).** `SubHeader(title, onBack, subtitle, actions)` keeps its signature but draws nothing in place: it registers a page in a `ShellBarState` provided by `CarnetApp` through a composition local, and the shell's one bar draws the last registered page. The 11 existing call sites, and those that PR #6 and PR #7 add, are untouched, so there is no conflict with the open PRs.
2. **Hoist every page's state to `CarnetApp`.** A sealed « current page » in the shell that computes title and actions. Explicit, but it moves the local state of eleven screens (opened series, opened day, routes) and conflicts with both open PRs.
3. **Navigation Compose with one `Scaffold` per destination.** The standard answer for a new app, but a rewrite of the whole navigation for a layout problem.

## Design

- `ShellBarState` holds an ordered list of registered pages; the bar shows the last one. A page registers when it enters the composition, updates its entry when title, subtitle, back or actions change, and removes its own entry when it leaves. Removal is by identity, so when page B replaces page A, the order in which Compose runs A's disposal and B's registration does not matter.
- A page entry is either a titled page or a search field (`query`, `onQueryChange`, `placeholder`, `onBack`).
- `SubHeader` outside a shell (a test, a preview) falls back to drawing itself inline, as today.
- The bar: with no registered page, the profile's name and age as text (or « Carnet Santé » when there is no profile), then the search icon when a profile exists, the lock, and the 30 dp avatar. With a titled page: back arrow, title (`titleLarge`, one line) and subtitle (`bodySmall`), the page's actions, then the 30 dp avatar when a profile exists. With a search page: back arrow and a filled, pill-shaped field that takes the focus when it appears.
- The profile page no longer hides the shell bar: it is a page like the others (« Profil et réglages »), without bottom bar as today.
- Search moves from `RecordsScreen` to the shell: the icon is in the bar on the three tabs, the state lives in `CarnetApp`, the results screen replaces the tab content and the bottom bar stays. Choosing a tab, changing profile or going back closes the search. The search icon leaves the Carnet title row; the export icon stays there.
- The busy progress line stays right under the bar.

## Left to the builder

Exact paddings and the transition between bar contents (a short cross-fade is welcome, not required).
