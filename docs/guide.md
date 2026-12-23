# User guide

How to set up the app and use each feature. For an overview, see the [README](../README.md).

- [One-time setup](#one-time-setup)
- [Run](#run)
- [Your account](#your-account)
- [Use it on your iPhone](#use-it-on-your-iphone)
- [Use it without Tailscale on the phone](#use-it-without-tailscale-on-the-phone)
- [Invite other people](#invite-other-people)
- [Keep every idea once](#keep-every-idea-once)
- [Ask for advice](#ask-for-advice)
- [Read a document](#read-a-document)
- [Get help with the wording](#get-help-with-the-wording)
- [Pictures](#pictures)
- [Music](#music)
- [Quote of the day](#quote-of-the-day)
- [Connect principles](#connect-principles)
- [Listen](#listen)
- [Research people](#research-people)
- [Report a bad AI result](#report-a-bad-ai-result)
- [Report a problem or suggest something](#report-a-problem-or-suggest-something)
- [Connect another app](#connect-another-app)
- [Back up](#back-up)

## One-time setup

You need JDK 21, Node 22.12 or later, and PostgreSQL 18. These steps assume PostgreSQL is on port **5433**. Run the commands in PowerShell from the project folder.

1. Create the database role and two databases. The first command asks you to choose a password for the new `knowledge` role (twice), then asks for your existing `postgres` password. The other two ask only for the `postgres` password.

   ```powershell
   $pg = "C:\Program Files\PostgreSQL\18\bin"
   & "$pg\createuser.exe" -h localhost -p 5433 -U postgres --pwprompt knowledge
   & "$pg\createdb.exe" -h localhost -p 5433 -U postgres -O knowledge knowledge
   & "$pg\createdb.exe" -h localhost -p 5433 -U postgres -O knowledge knowledge_test
   ```

2. Copy the settings file, then replace `change-me` with the `knowledge` password. Git ignores the copy.

   ```powershell
   Copy-Item backend\application-local.example.yml backend\application-local.yml
   notepad backend\application-local.yml
   ```

3. Install the frontend packages.

   ```powershell
   cd frontend; npm install; cd ..
   ```

4. For the AI features, install [Ollama](https://ollama.com) and download two free models. Ollama must be running when you use them.

   ```powershell
   ollama pull gemma4:e4b
   ollama pull bge-m3
   ```

   The first writes: advice, wordings, key points and ideas from documents. The second finds ideas by meaning. Everything else works without them.

## Run

Double-click `start.cmd`, wait for the backend to start, then open **http://localhost:8080**. Press Ctrl+C in its window to stop.

The window must stay open. It keeps the PC from going to sleep on its own while the app runs, but closing the laptop lid or choosing Sleep still makes the app unreachable.

## Your account

The first time you open the app on the PC, choose a name and a password. You are then the owner, and everything already stored belongs to you. A device stays logged in until you log out or do not use it for 180 days.

Your account is at the bottom of the left panel; on the iPhone it is the person at the top of the Library. There you can change your password, connect other apps, log out, and invite other people.

**Leaving?** People you invited can delete their account and whole library themselves, at the bottom of the same page. Your own account, the owner's, cannot be deleted in the app.

**Forgot your password?** Close the app, open PowerShell in the project folder and run `.\start.cmd -ResetPassword`. The window shows a link to choose a new one. Nothing in the library is lost.

## Use it on your iPhone

The iPhone and the PC use the same database on the PC, so there is nothing to synchronize. Tailscale gives the iPhone a private, encrypted connection to the PC from anywhere. Only your own devices, and those of people you share the PC with, can reach the app, unless you [open it to the internet](#use-it-without-tailscale-on-the-phone).

**Once, on the PC**

1. Install Tailscale and sign in: `winget install Tailscale.Tailscale`
2. In a new PowerShell window, give the PC a name that is easy to remember and says nothing about you, such as `tailscale set --hostname=my-library`. It becomes part of the address, which is listed publicly because it needs a certificate. Your notes are not. If another of your devices already has the name, Tailscale adds a number.
3. Run `tailscale serve --bg 8080`. If it shows a link, open it, allow HTTPS, and run the command again. The setting survives restarts.
4. Close the app if it is running, then start it with `start.cmd`. It prints the iPhone address, such as `https://my-pc.example.ts.net`.

**Once, on the iPhone**

1. Install Tailscale from the App Store, sign in to the same account, and connect.
2. Open the iPhone address in Safari, tap Share, then **Add to Home Screen**.
3. Open the app from its new icon while connected and log in there. It then also stores what it needs to open offline.

**Without a connection**, the app still opens and keeps new ideas on the iPhone. They are sent when you next open it and the PC can be reached. Do not delete the icon while ideas are waiting: they would be lost. Browsing and filing need the connection.

**If you rename the PC later**, its address changes. First open the app on the iPhone and let waiting ideas be sent. Then rename the PC, run `tailscale serve --bg 8080` again (or `tailscale funnel --bg 8080` if the app is open to the internet), restart the app, and add the new address to the Home Screen. Change it in the shortcut below too.

### Share from YouTube, X or Safari

The shortcut needs a key: in the app, open your account, press **Connect an app**, name it *Shortcut* and copy the key.

Then, in the Shortcuts app, create a shortcut named *Save to Knowledge*:

1. In its details, turn on **Show in Share Sheet** and accept URLs and Text.
2. Add **Get URLs from Input**, using the Shortcut Input.
3. Add **Get Item from List**: First Item.
4. Add **Ask for Input**: Text, with the question "What is the idea?".
5. Add **Get Contents of URL** with your iPhone address followed by `/api/inbox`. Set Method to POST. Under Headers, add `Authorization` with the value `Bearer `, a space and your key. Set Request Body to JSON, and add two Text fields: `url` with the item from step 3, and `text` with the answer from step 4.
6. Add **Get Dictionary Value**: the value for `id` in Contents of URL.
7. Add **If** that value *has any value*: **Show Notification** "Saved". **Otherwise**: **Show Alert** "NOT saved. Is the app running on your PC?".

You can leave the idea empty to save only the link. The shortcut cannot hold ideas back like the app does: if the PC cannot be reached, or the app is not running on it, nothing is saved and you need to share again later.

## Use it without Tailscale on the phone

Normally only devices with Tailscale switched on reach the app. You can open the same address to the whole internet instead, for free. The phone then needs nothing but a connection, and the icon on its Home Screen stays as it is. Tailscale stays on the PC.

**Before you open it**, create your account on the PC and choose a password that is long and used nowhere else, such as four unrelated words. Strangers and their programs will find the address, and then your password is what protects your library. Everybody else with an account needs a good one too.

**Open it**, in PowerShell on the PC:

```powershell
tailscale funnel --bg 8080
```

It can take some minutes until the address works everywhere. The setting survives restarts, and `start.cmd` shows whether the app is open.

**Close it again**, so that only devices with Tailscale reach the app:

```powershell
tailscale funnel reset
tailscale serve --bg 8080
```

What the app does against strangers: nothing can be read or saved without logging in. After five wrong passwords from one place, or thirty for one account, each further try costs a longer wait, up to an hour. If somebody else's tries block you, log in on the PC, where this limit does not apply; devices already logged in are not affected. Keep Windows and the app up to date.

The connection is encrypted as far as your PC. [Tailscale limits the speed](https://tailscale.com/docs/features/tailscale-funnel), so uploading large documents may take longer than with Tailscale on both sides.

## Invite other people

Family and friends can use the app on your PC, each with a library of their own. In the app nobody sees another person's library, not even you.

1. Set up Tailscale on the PC as described [above](#use-it-on-your-iphone).
2. If you [opened the app to the internet](#use-it-without-tailscale-on-the-phone), skip this step. Otherwise, in the Tailscale admin console, under **Machines**, open the menu of the PC, choose [**Share**](https://tailscale.com/docs/features/sharing) and send the person the invitation. They install Tailscale, accept it, and can then reach this PC but none of your other devices.
3. In the app, open your account and press **Invite someone**. Send them the link. It works once, within 7 days.
4. They open the link and choose a name and password. On an iPhone they then add the app to the Home Screen and log in once more there, because its icon does not share logins with Safari.

Good to know:

- **Everything is on your PC.** The app works for them only while your PC is on and the app is running. Tell them that whoever controls the PC could read its database directly, and [back up](#back-up) for everybody.
- **The models take turns.** They answer one request at a time, so several people at once have to wait. Documents of different people are read in turn, one section each.
- **Your keys stay yours.** ElevenLabs and Tavily are used only for you. The others hear the browser's voice, and their facts come from Wikipedia.
- **Forgotten passwords.** Press **New password link** next to their name and send them the link.
- **Remove** deletes a person's account and whole library for good. They can also do it themselves. Backups you made earlier still hold their data, so delete those too if they ask. If you shared the PC with them in Tailscale, stop that too.

## Keep every idea once

![Filing a Vietnamese quote, with the five closest principles in the library](images/file.png)

When you file an idea from the Inbox, the app shows the five principles closest in meaning, also when one is in English and the other in Vietnamese. Choose one to add the idea to it as another version, or press **It is a new principle**. You see the same list while you write a new principle in the Library.

The list is a hint, not a verdict: the closest principle is often related without being the same. If what you expect is missing, search for it.

**Merge two principles** that turn out to say the same:

1. Open one of them, press **Merge** and choose the other.
2. Choose which title and explanation should stay.
3. Press **Merge the two**.

All versions, tags and connections come together, and the other title and explanation are kept as a version. The principle that stays keeps its own category and picture, and takes over the other's only if it has none. A merge cannot be undone.

This uses the free search model `bge-m3` on your PC. When Ollama is off, the app compares words instead and says so. After you add many ideas at once, it needs a few minutes to prepare them; the list says so and updates by itself.

## Ask for advice

Press **Ask** and write what is on your mind, in English or Vietnamese. The app finds the principles and quotes that fit by meaning, not only by words, and the model on your PC answers from them. The numbers in the answer lead to what it is based on. You can ask follow-up questions.

It needs the two models from the [setup](#one-time-setup). Without `bge-m3`, ideas are found only by shared words. After you add many ideas at once, it takes a few minutes until all can be found by meaning.

- **Nothing is stored.** The conversation is only in the open page. It is gone when you press **New conversation**, reload or close the app.
- **The internet** is used only when a question needs facts, and only then are a few search words sent to Wikipedia. Your question and your notes stay on the PC. The page shows which words were sent. Clear **Look up facts on the internet** to prevent it.
- **Health and law.** These answers use only looked-up facts, not your principles, and do not replace a professional.
- **Check what matters.** It is a small model: it can stretch a principle too far or misunderstand a source.

**Search the whole web.** Wikipedia has little about news, prices or products. If you have a key for [Tavily](https://tavily.com), add it to `backend\application-local.yml` and restart the app. The search words then go to Tavily instead.

```yaml
knowledge:
  advice:
    tavily-key: "your key"
```

## Read a document

![Choosing which chapters of a book to read](images/chapters.png)

Open **Inbox**, press **Read a document**, then **Choose a file**: a PDF, EPUB, Word (`.docx`), text or Markdown file of up to 300 MB. Then choose the chapters you want, or the whole document. The free model on your PC reads them and lists the principles it finds: first up to ten main ideas, taken from everything it read, then the rest, both in reading order. Each comes with the passage it is based on and the page or chapter.

- **Chapters.** They come from the file's own table of contents if it has one. If not, the app finds the headings in the text with the help of the model, or, when there are none, the model divides the document and makes up the titles. That usually takes a few seconds. Such a list can miss a chapter; its text is then part of the one before. You can add more chapters later under **Read more chapters**. Documents of only a few pages are read at once.
- **Check an idea.** Press the page or chapter under a passage to read it where it stands, with the text around it.
- **Choose what to keep.** Tick ideas and press **Send to the inbox**, then file them as usual. Nothing else enters your library. Check the title and author at the top first, because they go along with each idea.
- **Time.** On a graphics card with 6 GB, a book of 240 pages took five minutes. Long books take up to an hour. You can leave the page or close the app; it continues where it stopped. While it reads, Ask answers a little later and no new pictures are drawn by themselves.
- **How far to trust it.** The passages are always the document's own words. The titles and explanations are the model's, so read the passage too. It is a small model: it misses some ideas and lists some weak ones.
- **Page numbers** count the pages of the PDF, which often differ from those printed in the book.
- **Not possible:** scanned books, whose pages are pictures, and Kindle files (`.azw3`, `.mobi`), which you can convert to EPUB with [Calibre](https://calibre-ebook.com).

Nothing leaves your PC. The app keeps the text of the document but not the file, and deletes it when you remove the document.

## Get help with the wording

A principle should be short and make sense without the quote, which is hard to write. When you add, file or edit one, press **Help me write it**: the app suggests up to three wordings from the quote, or one for each idea if a note holds several. Each comes with a category and tags, taken from yours where they fit; a category you do not have yet is marked as new. What you entered as category or tags yourself is kept. Choose one and change it as you like. Nothing is saved until you save it.

It is free and private, because the model runs in Ollama on your PC (see the [setup](#one-time-setup)). It is a small model and can miss the point, so compare the suggestion with the quote. The first request after a break takes longer, about 20 seconds, because the model has to load.

## Pictures

![A principle with its picture](images/principle.png)

Every principle can have a picture. The text model thinks of a scene that fits the idea, and an image model draws it. Both are free and run on your PC, so your notes stay there.

1. Double-click `setup-pictures.cmd` once. It downloads about 5.3 GB to `.knowledge-app\pictures` in your user folder.
2. While the app runs and nobody is using the text model, it draws the principles that have no picture yet, newest first. Ollama must be running.

On the page of a principle you can **draw another picture** or **remove** it; a removed one is not drawn again by itself. To draw only when you ask, set `knowledge.pictures.automatic` to `false` in `application.yml`. If drawing fails, the reason is in `last-run.log` in the same folder.

## Music

**Music** plays calm piano pieces by Bach, quietly and one after another. Its button is at the bottom of the left panel; on the iPhone it is the note at the top of the Library. It is off until you turn it on, and pauses while something is read aloud. If you leave it on, it continues at your first click the next time you open the app. On the PC you can set the volume and skip a piece; on the iPhone use its volume buttons and lock screen.

The recordings are by Kimiko Ishizaka, who gave them to the public domain (CC0), and the sources are in `frontend/public/music/README.txt`.

## Quote of the day

The Library opens with one quote you saved. It is the same on the PC and the iPhone all day, and none returns until all have had a turn.

**Discover a new one** shows a quote from [Wikiquote](https://en.wikiquote.org) instead, which you can save to the Inbox. While you have saved no quotes, the app shows it by itself. Volunteers choose these quotes, so some are political or tied to the news. Only today's date is sent to Wikiquote.

## Connect principles

**Graph** is a map of your principles. Each category has its own area, and dots grow with the number of versions. Choose a dot to see its details, the people who said it, its tags and what it is connected to. Choose the name of a category to go there, or type in **Find on the map**. **People** and **Tags** add everyone or every tag to the map. Drag to move, and scroll or pinch to zoom.

There are two ways to connect principles:

- **Yourself:** choose one, press **Connect**, then choose the other. You can add a reason. The same is possible on a principle's page, under **Connected principles**.
- **With suggestions:** choose one and press **Find connections**. The free model on your PC reads your other ideas and proposes the ones that may belong together, with a reason. Dotted lines show them on the map. Nothing is saved until you press **Connect…**, where you can change the reason first. It is a small model, so expect some proposals to miss. In a library of more than about 60 principles, each try reads a different random part, so **Look again** can find more.

## Listen

Press **Listen** on a principle to hear it, followed by everyone's wording. Each quote and each person's profile has its own Listen button.

Without any setup, the browser's own voice reads, for free. For a more natural voice, add an [ElevenLabs](https://elevenlabs.io) key to `backend\application-local.yml` and restart the app:

```yaml
knowledge:
  speech:
    elevenlabs-key: "your key"
```

- **Cost.** The chosen model uses about one credit for two characters. Every recording is kept in `.knowledge-app\recordings` in your user folder, so listening again is free. Texts over 3,000 characters, and everything once your credits run out, are read by the browser's voice.
- **Privacy.** The text you listen to is sent to ElevenLabs. Without a key, the app sends it nowhere, although some browsers use an online voice of their own.
- **Another voice.** Change `knowledge.speech.voice` in `application.yml` to another ElevenLabs voice ID.

## Research people

On a person's page, press **Research this person** and choose the right one from the Wikipedia articles found. The app then shows Wikipedia's introduction, checks whether your saved quotes appear on Wikiquote, and picks out up to four key points. If nobody fits, it offers a web search link.

It is free and needs no account. The key points come from a small AI model that [Ollama](https://ollama.com) runs on your PC, so Ollama must be running with the model from the [setup](#one-time-setup).

Without Ollama you still get everything except the key points. Each point is shown with the sentence it is based on, and the app drops any point whose sentence is not in the article. The model can still word a point badly, so read the sentence too.

**Privacy.** Only the person's name and the article you choose are sent to Wikipedia and Wikiquote. Your quotes and notes stay on your PC.

## Report a bad AI result

The models can be wrong, or write something offensive. **Report a problem** stands under everything they make: answers, wordings, suggested connections, pictures, key points about people and ideas from documents. You can add what is wrong.

Reports go to the owner of the PC, who reads and deletes them on the account page. A number next to the owner's name shows how many there are. A report contains only the text it names before you send it, not the rest of your library. For a picture that is the title of the principle, so describe what is wrong with it. Nothing is sent to anyone outside the PC.

## Report a problem or suggest something

Press **Feedback** in the left panel. On a phone the link is at the end of the Library, and on your account page. Choose **A problem** or **A suggestion**, and write it in your own words.

It goes to the same list on the owner's account page. A problem also sends which browser you use and which page you came from, but nothing from your library.

**Get a notification.** The owner can press **Notify me on this device** on the account page, under **Reports and suggestions**, on each phone or computer that should be told about new ones. A test notification follows at once.

- On an iPhone this needs iOS 16.4 or later, and works only in the app opened from its Home Screen icon, not in Safari.
- A computer can only use it through the `https://` address or `http://localhost:8080`, and shows it while its browser runs.
- Notifications travel through the maker of the browser, such as Apple or Google. They are sent empty, so the maker learns that there is something new, but not what or from whom.

## Connect another app

Another app of yours, such as a book reader, can send ideas to the Inbox with the book, author, page and your note. See [Sending ideas from another app](api.md).

## Back up

```powershell
$env:PGOPTIONS = "-c app.all_accounts=on"
& "C:\Program Files\PostgreSQL\18\bin\pg_dump.exe" -h localhost -p 5433 -U knowledge --enable-row-security -Fc -f knowledge.dump knowledge
$env:PGOPTIONS = ""
```

The first line includes the libraries of all accounts. **Without it the backup would be made, but empty.** Keep the file outside this folder, because it contains everybody's notes.

To restore it into a new, empty database:

```powershell
$pg = "C:\Program Files\PostgreSQL\18\bin"
& "$pg\createdb.exe" -h localhost -p 5433 -U postgres -O knowledge knowledge_restored
& "$pg\pg_restore.exe" -h localhost -p 5433 -U knowledge --no-owner -d knowledge_restored knowledge.dump
```
