# Run a tournament

In about 20 minutes you will take a four-team tournament from an empty form to a finished bracket: create it,
register teams, approve them, generate the bracket and enter the results.

> **Status:** current · **Verified:** 9 December 2026 on a local stack, on the code at `f24a113`

## Before you start

- Finish [Run DotaOps locally](run-locally.md). The app must be open at <http://localhost:3000> with the demo data.
- Every demo account has the password `DotaOpsDemo123!`. It is for your own machine only.

You will switch between five accounts:

| Account | Who it is |
| --- | --- |
| `demo.organizer@dotaops.local` | The organizer |
| `demo.player1@dotaops.local` | Captain of Ljubljana Wardens |
| `demo.player6@dotaops.local` | Captain of Adriatic Ravens |
| `demo.player11@dotaops.local` | Captain of Alpine Aegis |
| `demo.player16@dotaops.local` | Captain of Roshan Hunters Club |

To switch accounts, open **Profile**, select **Sign out**, and sign in again with **Login**.

## 1. Create the tournament

1. Sign in as the organizer and select **Organizer** in the top menu.
2. Select **New tournament**.
3. Fill in three fields and leave the rest:

   | Field | Value |
   | --- | --- |
   | Name | `Tutorial Cup` |
   | Series | Best of 1 |
   | Max teams | `4` |

4. Select **Create draft**.

The tournament page opens with the mark **Draft** and the words "Not public". Only you can see it.

## 2. Publish it

Select **Publish** and confirm.

The mark changes to **Open** and the page says "Published. Teams can now find it." Registration is open, because
the form set "Registration opens" to the moment you created the tournament.

## 3. Register four teams

Do this once for each of the four captains:

1. Sign out, then sign in as the captain.
2. Open **My team** and assign Carry, Mid, Offlane, Soft support and Hard support to five different players.
3. Select **Tournaments**, then **Tutorial Cup**.
4. Select **Register your team**, then **Send registration**. The two fields are optional.

The page says "Registration sent. The organizer will review it." and shows the status **Pending review**.

Only a captain sees the button. The registration keeps the same five players. Captains can correct their positions before the organizer starts the tournament.

## 4. Approve the registrations

1. Sign in as the organizer again. The bell shows four new notifications.
2. Select **Organizer**, then **Tutorial Cup**. The **Registrations** tab lists four teams under "Waiting for
   review".
3. Select **Approve** for each team.

![Four registrations waiting for review](../screenshots/tutorials/run-a-tournament-registrations.jpg)

Each team moves to "Accepted", and the counter ends at "4 of 4 slots".

## 5. Generate the bracket

Open the **Bracket** tab and select **Generate bracket**.

![The generated bracket: two semifinals and a final](../screenshots/tutorials/run-a-tournament-bracket.jpg)

You get two semifinals and a final. Seed 1 meets seed 4, and seed 2 meets seed 3. No seeds were set by hand, so the
teams are seeded in the order in which they registered. The final has no teams yet: its two places wait for the
winners.

## 6. Move the start time, then start

A tournament cannot start before its start time, and the form set that time a week ahead. Move it:

1. Open the **Settings** tab and find **Schedule**.
2. Set both **Registration closes** and **Starts** to a time two minutes ago. Registration must close no later
   than the start.
3. Select **Save changes**. The page says "Changes saved."
4. Select **Start tournament** and confirm.

The mark changes to **Live** and the page says "The tournament is live." Registration and reviews are now closed.

## 7. Enter the results

1. Open the **Matches** tab. It shows two matches under "Ready to play" and the final under "Waiting for teams".
2. Select the first semifinal to open it.
3. Under **Result**, enter `1` for one team and leave `0` for the other. Select **Save result**.

![A match opened for its result](../screenshots/tutorials/run-a-tournament-match.jpg)

The match moves to "Finished" and the winner appears in the final. Nobody moved the team by hand: the backend
advanced it and wrote a line to the advancement log.

4. Enter a result for the second semifinal. The final moves to "Ready to play".
5. Enter a result for the final.

**Mark live** is optional. Use it at a real event to show that a match is being played. **Link game** attaches a
real Dota 2 game to the match; [Import a match](import-a-match.md) shows that.

## 8. Finish the tournament

Select **Finish tournament** and confirm. The mark changes to **Finished**.

Select **Public page** to see what a visitor sees:

![The public page of the finished tournament](../screenshots/tutorials/run-a-tournament-finished.jpg)

## What you have now

A finished tournament with three matches, made only through the application. Behind the pages, the run left:

| Where | What |
| --- | --- |
| `match_advancement_audit_logs` | 2 rows, one for each semifinal winner |
| `notification_outbox` | 8 inbox notifications: 4 for the organizer, 4 for the captains |
| `audit_log` | A row for every change of a match, with the organizer as the actor |

Where to go next:

- [Tournaments](../features/tournaments.md), [Registration and check-in](../features/registration-and-check-in.md),
  [Groups and brackets](../features/groups-and-brackets.md) and
  [Matches and results](../features/matches-and-results.md) explain the rules behind each step.
- [Import a match](import-a-match.md) brings a real game into the application.

## If it fails

| What you see | Cause | What to do |
| --- | --- | --- |
| "The scheduled start time has not arrived." | The start time is still in the future | Do step 6 |
| "Registration close time must be before or equal to tournament start time." | Only one of the two times was moved | Set both to the same time |
| "Finish or cancel the remaining matches before closing the tournament." | A match has no result yet | Enter the result of every match, then finish |
| There is no **Register your team** button | The account is not the captain of a team, or registration has closed | Use an account from the table above, before step 6 |
| There is no **Organizer** entry in the menu | You are signed in as a player | Sign in as the organizer |

## How this page was checked

The steps were run on 9 December 2026 on Windows 11, on a fresh clone and an empty local database with the demo
seed.

- Steps 1, 2 and 4 to 8 were done in the browser, as written.
- In step 3, the first captain registered in the browser. The other three registered with the same request sent
  directly to the API.
- The first and the third row of "If it fails" were reproduced. The other three come from the code.
- The rows of "What you have now" were read from the database after the run.
