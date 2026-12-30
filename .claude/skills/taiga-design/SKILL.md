---
name: taiga-design
description: TAIGA Games visual and motion rules (neo-brutalist). Read before creating or changing any screen, component, glyph or transition in this app.
---

# TAIGA Games design rules

Visual changes only. Never change game logic, rules or online sync as part of a restyle.

## Colour
| Token | Hex | Use |
|---|---|---|
| Orange | `#FF4D00` | Billiards ground; selection on dark grounds |
| Black | `#000000` | Chrome, selection on orange and white |
| Charcoal | `#242424` | Hand cricket ground |
| White | `#FFFFFF` | Carrom ground; available items on dark and orange |

- No gradients, shadows, translucency or tints of these.
- Game art (felt, balls, boards, coins) may use its own colours.

## Selection
| Ground | Selected | Available |
|---|---|---|
| Orange | Black | White |
| White | Black | Grey `#767676` |
| Black, charcoal | Orange | White |

## Type
- Montserrat only. Weights: 900 (titles, selected, numerals), 700 (small emphasis), 500 (sentences).
- Scale (sp): 128 score · 52 slab title · 40 greeting · 36 setup name · 26 joining words · 22 list item · 14 body · 13 label.
- A bottom wordmark spans the page margins exactly, aligned with the outer edges of the arrows.

## Layout
- Page margin 24dp. No borders or decorative dividers. Buttons are pills; boards may have rounded corners; nothing is a square tile.
- Choices are bare text in a list. Configuration reads as a sentence ("Aryan K versus … in a …"). Use "an" before 8-ball.
- Home: full-bleed slabs, one per game, no gaps.

## Glyphs (one job each)
| Glyph | Job |
|---|---|
| Arrow | Navigation |
| Dot after a name | Online now |
| Plus | A person who is in |
| Asterisk | A setting's marker (default) |
| 3-oval blob | Connector between two choices |

- Hands come from the Allkin set (`Hands.kt`). No emoji, no icon libraries.
- Add a shape only when it has a new job, and add it to this table.

## Arrows
- Down-left = back (bottom left). Down-right = offline. Up-right = online or forward.
- Pair order: offline, then online. 68dp, no labels; give each a content description.

## Buttons
- Fully rounded pills only, black or grey `#2E2E2E`; orange for the one main action. Never square.

## In play
- No game title and no navigation arrows. Back lives in the menu.
- Controls are bare text, lines and pills.
- A spectator may have a react control (its glyph is still open; not the asterisk).

## Motion
- **Screen change:** an arrow in the destination's colour grows from the tap (180ms) until it covers the screen, the route swaps, then it leaves the same way (170ms). Forward goes up-right, back goes down-left. Touches are ignored while it runs.
- Off when the system animator scale is 0.
- No bounce, no fades.
- Proposed, not yet agreed: plus snaps on with a quarter turn; asterisk spins once when a default changes; blob ovals pop in one by one; scores roll; your name turns orange on your turn; one full-screen word for big moments.

## Code
- Tokens, type, arrow and transition live in `Brand.kt`. Use them; do not redeclare colours per screen.

## Check before finishing
1. Only the four colours outside game art?
2. Selection follows the table?
3. Every button fully rounded?
4. Each glyph doing its one job?
5. No title or arrows during play?

## Setup screens
- One component, `SetupPoster`, for every game. Format, mode, players and settings are chosen there and nowhere else.
- Order: name, "versus", players, "in a" or "in an", modes joined by the blob to "match"/"tourney" (so it reads "in a killer match"), arrows, wordmark.
- An impossible combination hides the launch arrow and says why in one line.
- A setup screen never scrolls; it scales down instead. Only the open-matches list may scroll.
- The blob sits on the selected row. A second list belongs to what it describes: bot levels join "BOT", not the mode.
- Labels never wrap.
- Offer "tourney" only for modes that have one; otherwise show "match" alone. A game with no tourneys at all drops both and reads "in classic".
- Keep joining words close to the options in size: name 36sp, "versus" and "in" 26sp, options 22sp, settings 20sp.

## Wordmark
- Always `TaigaWordmark` (the outline from two017/TAIGA). Never type "TAIGA" in a font as the logo.
- Greetings end in "!"; only "Up late" ends in "?".

## Hand cricket
- Tourney is its own pill on the setup screen, not a setting. The sentence reads "Aryan R versus ARYK in 6 balls".
- Tourney lobby: "n/4 in", names with plus, one row per setting (name, value, chevron). One row open at a time. Start arrow fades until it can be used.

## No text arrows
- Never write "→" or "↗" in a string. Use the arrow glyph or say it in words.

## Panels
- Stats and labels sit straight on the ground, not on tiles. Only boards are square.
