# Talking with the AIs (fork)

`TableTalk.java`: the AI seats read the chat, answer, and keep their word. There is no language model and no service behind it: a message
is read for what it wants (English and Spanish), so it works without internet and a sentence it doesn't know gets a short friendly answer.

| You write | What happens |
|---|---|
| "Truce?", "let's make a peace", "¿tregua?" | The AI thinks about it (its temper, what you did to it lately, who is ahead). Yes: it doesn't attack you for some turns |
| "attack Bram", "let's go after Hana together", "ataca a Bram" | Yes: that player is its first choice until the turn it names |
| "Who is the biggest threat?", "why did you attack me?" | It says what everybody at the table could see: life, boards, cards in hand (a number) |
| "yes" / "no" | Answers the AI's own offer: an AI that is losing asks for a truce by itself, or for help against the leader |

- **To somebody in particular.** `/whisper Aria let's attack Bram` (also `/w`, `/susurrar`), or pick the name beside the text field. Only the two of
  you read it, not the host's page, not the spectators, and it is in nobody else's log. The AI answers in a whisper too. It works between people as well.
- **A deal is real.** `SmartAi.politics` (engine/patches) asks which player a seat spares and which it goes after, whenever that AI chooses
  whom to attack. It ends on its turn, when you attack the AI you made peace with, or when you call it off. An AI with nobody else left to attack attacks you.
- **Four tempers**: warm, sly, hot, careful. Every game deals them out anew.
- **Your deals** are in a strip at the top of the chat. Only you see yours.
- **Nothing is given away**: an AI never tells its hand, and deals don't change what it can see.
- **Settings > Cards and table > AI players in the chat**: Talk, Only answer, Quiet (`aiTalk`: `on|answers|off`, the host's choice counts for the room).
- To a table: `{"type":"talk","ais":["Aria"],"deals":[{...}]}`; a chat line may carry `"to"` (whisper) and `"ai":true`.
- Tests: `talkWords talkLines talkDeal talkRoom` (TableTalkTests.java).
