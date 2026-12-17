# Colonies at War 0.4.5 (17 Dec 2026)

A fix release: logging in no longer repeats every caravan letter you ever got. Nothing else changes; worlds from 0.4.4 and older load as they were.

## The fix

- **At login you are shown only the letters that came while you were away, each once.** Until now every login listed all your unread caravan letters again (up to 8, then "and N more"), even the ones about things you saw happen while you were online, and the same letters came back at every login until you typed /caravan letters. Now the mod remembers where your letters stood when you logged out, and the next login shows only what arrived after that. A letter shown at one login is not shown at the next.
- **/caravan letters still lists every unread letter.** Logging in marks nothing as read, so /caravan letters and the Letters page of the Allies tab show the same unread letters as before and mark them read as before.
- **The first login after the update** shows one line with the number of letters you have not read yet, "N unread letters - /caravan letters", instead of listing them all; after that, each login shows only the new ones. The same one line shows when you start managing a colony that already has unread letters.
- Nothing to do on your side: update the mod on the server. Players on 0.4.4 can still join a 0.4.5 server, and the letters you have keep their read marks.
