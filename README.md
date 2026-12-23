# Knowledge

[![Tests](https://github.com/hhaaon/My-knowledge-app/actions/workflows/tests.yml/badge.svg)](https://github.com/hhaaon/My-knowledge-app/actions/workflows/tests.yml)

A personal library that stores each idea **once**, with everyone's way of saying it underneath.

The same idea turns up in books, videos and podcasts, worded differently each time. In most note apps that becomes ten separate notes. Here it becomes one *principle* that grows richer with every new quote and source.

![The library, with a quote of the day and principles grouped by category](docs/images/library.png)

It runs on your own computer, works on your iPhone wherever you are, and uses AI models that run locally. No subscription is needed. Family and friends can join, each with a private library of their own.

## Features

- **Quick capture.** Save a thought in seconds and sort it later. On the iPhone this also works offline.
- **One idea, many voices.** Browse by category, tag, person or search, and see how different people put the same idea.
- **No duplicates.** When you file an idea, see the principles closest in meaning, in English or Vietnamese. Merge two that say the same without losing a word.
- **Advice from your own library.** Ask a question and get an answer built on your principles, with links to the ones it used. Facts are looked up on Wikipedia when needed. Questions and answers are never stored.
- **A map of your ideas.** See how principles connect, and let a local model suggest links you missed.
- **Read a whole book, or just one chapter.** Give it a PDF, EPUB, Word or text file and pick the chapters you want. A local model goes through them and lists the principles, each with the exact passage and page, and you choose which to keep.
- **Help with wording.** Turn a quote into a short, clear principle, with a suggested category and tags. Tuned for English and Vietnamese.
- **Research on people.** Look up who said it on Wikipedia, with key points that are each backed by a sentence from the article.
- **A picture for each idea**, drawn by an image model on your own graphics card.
- **Share the app, not your notes.** Invite people with a link. The database itself keeps every library apart.
- **Open to your other apps.** A book reader, for example, can [send ideas](docs/api.md) with the book, author and page.
- **Extras.** A quote of the day, reading aloud, and calm piano music.

The app suggests and you decide: AI suggestions are never saved to your ideas or connections without your approval.

**One idea, however it is worded.** A Vietnamese quote finds the English principle it belongs to.

![Filing a Vietnamese quote, with the five closest principles in the library](docs/images/file.png)

**A map of your ideas**, with connections suggested by a local model.

![A principle on the map, with suggested connections shown as dotted lines](docs/images/map.png)

**Advice built on your own principles**, with the ones it used.

![An answer to a question, with the principles it is based on](docs/images/ask.png)

**Principles from a book**, each with the passage it is based on.

![The main ideas of a chapter, with their passages](docs/images/document.png)

**The same library on the iPhone.**

<p align="center">
  <img src="docs/images/phone-library.png" width="280" alt="The library on an iPhone-sized screen">
  &nbsp;&nbsp;
  <img src="docs/images/phone-map.png" width="280" alt="The map in dark mode on an iPhone-sized screen">
</p>

<sub>The notes and people in these screenshots are invented. The book is *As a Man Thinketh* by James Allen, which is in the public domain.</sub>

## How it works

```mermaid
flowchart LR
    PC[Browser on the PC] --> API
    Phone[iPhone app] -->|HTTPS through Tailscale| API
    API[Spring Boot API] --> DB[(PostgreSQL)]
    API --> LLM[Ollama<br>text and search models]
    API --> IMG[stable-diffusion.cpp<br>image model]
    API --> Wiki[Wikipedia and Wikiquote]
```

| Part | Built with |
|---|---|
| Backend | Java 21, Spring Boot 4, PostgreSQL 18, Flyway |
| Frontend | React 19, TypeScript, Vite, TanStack Query, D3 |
| AI | Gemma 4 E4B and BGE-M3 in Ollama, FLUX.2 klein 4B in stable-diffusion.cpp |

Some decisions behind it:

- **Small models get small jobs.** Suggesting connections takes two requests, one to propose and one to judge, because a small model pads its first list with far-fetched links.
- **Closest, not "the same".** In a trial with 36 sayings, no similarity score could tell the same idea from a merely similar one. So the app shows the five closest principles and never claims a match.
- **AI claims are checked in code.** A key point about a person is dropped if the sentence it cites is not in the article. An answer that names someone away from their own quote gets a warning.
- **Principles do not answer medical or legal questions.** Those use only looked-up facts, however well a principle seems to fit.
- **Nothing captured gets lost.** Ideas are stored on the device first and removed only once the server confirms. Sending one twice is harmless.
- **AI is optional.** Without the models, capturing, filing, browsing and connecting ideas by hand still work.

## Getting started

The start and setup scripts are for Windows. You need JDK 21, Node 22.12 or later, and PostgreSQL 18. [Ollama](https://ollama.com) is needed only for the AI features.

1. Follow the [one-time setup](docs/guide.md#one-time-setup) to create the database and enter its password.
2. For the AI features, run `ollama pull gemma4:e4b` and `ollama pull bge-m3`.
3. Double-click `start.cmd`, open http://localhost:8080 on the same computer, and create your account.

The [user guide](docs/guide.md) explains every feature, using the app on an iPhone, inviting people, and backups.

> [!WARNING]
> The app is made for you and people you know. At first it can be reached only from your PC, and with Tailscale also from your own devices. Read [this section](docs/guide.md#use-it-without-tailscale-on-the-phone) before you open it to the internet.

## Development

Run the two parts in separate terminals, then open http://localhost:5173:

```powershell
cd backend; .\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=local"
```

```powershell
cd frontend; npm run dev
```

Run the checks:

```powershell
cd backend; .\mvnw.cmd verify      # needs the knowledge_test database, which it empties
cd frontend; npm run build; npm run lint
```

| Folder | Contents |
|---|---|
| `backend/` | REST API, organized by feature, and the database migrations |
| `frontend/` | The web app, which can be installed on the iPhone |
| `docs/` | User guide, [API for other apps](docs/api.md) and [third-party licences](docs/third-party.md) |

## Status

In development. Next:

- [ ] Import notes from Obsidian

## Licence

Copyright © 2026 hhaaon. All rights reserved. You are welcome to read the code; please ask before using it. Third-party components keep [their own licences](docs/third-party.md).
