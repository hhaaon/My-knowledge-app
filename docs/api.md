# Sending ideas from another app

Another app, such as a book reader, can send ideas to the Inbox. You then file them in Knowledge, where the book, author, page and proposed principle are already filled in. Another app never writes to the library itself, so the same idea from two books can still end up under one principle.

## Send an idea

Your app needs a key, so that ideas reach the right person's Inbox. In Knowledge, open your account, press **Connect an app** and copy the key. It can only add ideas: it cannot read or change anything. Keep it as secret as a password.

`POST http://localhost:8080/api/inbox` with `Content-Type: application/json` and `Authorization: Bearer <key>`:

```json
{
  "clientId": "0b0f4c1e-7f0a-4a52-9f5e-3d1f0f6f7c11",
  "text": "The passage, exactly as the book says it.",
  "person": "Author of the passage",
  "comment": "What I think about it",
  "source": { "type": "BOOK", "title": "Title of the book", "url": "https://example.com/book" },
  "locator": "p. 42",
  "principle": { "title": "The idea in a few words", "statement": "The idea in one sentence." }
}
```

| Field | |
|---|---|
| `text` | Required, unless you send a `url`. |
| `clientId` | A UUID your app creates once for each idea and keeps. Strongly recommended: sending it again does not store the idea twice. |
| `person` | Who said it. |
| `comment` | The reader's own note. |
| `source` | `type` and `title` are required, `url` is optional. Types: `BOOK`, `VIDEO`, `COURSE`, `X_POST`, `ARTICLE`, `OTHER`. |
| `locator` | Where in the source: a page, chapter or time. |
| `principle` | Your app's proposal. `title` is required, `statement` is optional. |
| `url` | A link when there is no `source`. |

Links must start with `http://` or `https://`.

| Answer | Meaning | What your app should do |
|---|---|---|
| `201` | Stored. The body has the item with its `id`. | Mark the idea as sent. |
| `400` | Something is missing or wrong; `detail` says what. | Show it. Trying again does not help. |
| `401` | The key is missing or was removed. | Ask for a new key. Keep the idea and send it later. |
| `403` | Your app's address is not allowed, see below. | |
| No answer | The PC is off or Knowledge is not running. | Keep the idea and send it later with the same `clientId`. |

Knowledge does not update an idea that was already sent. If the reader changes a note later, change it in Knowledge too.

## Example

```js
async function sendToKnowledge(idea, key) {
  const response = await fetch('http://localhost:8080/api/inbox', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${key}` },
    body: JSON.stringify(idea),
  })
  if (!response.ok) throw new Error((await response.json().catch(() => null))?.detail ?? `Not saved (${response.status})`)
  return response.json()
}
```

## Where your app runs

- **On the same PC, from its own server or as a desktop program:** the key is enough.
- **As a web page that sends from the browser:** browsers block this until Knowledge allows the page's address. Add it to `connected-apps` in `backend/src/main/resources/application.yml` and restart Knowledge. Separate several with commas.

  ```yaml
  knowledge:
    connected-apps: http://localhost:3000
  ```

  Allowed pages can only add ideas to the Inbox. They cannot read or change anything.
- **On your phone or another device:** use the Tailscale address that `start.cmd` prints, instead of `http://localhost:8080`. The device needs Tailscale, unless you opened the app to the internet.

If you opened Knowledge to the internet, so is this address: whoever has a key can add ideas from anywhere.
