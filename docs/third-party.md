# Third-party components

What the app bundles, downloads or calls, and the conditions to respect when distributing it. Check the current terms before a release.

| Component | Used for | Licence or terms |
|---|---|---|
| [Gemma 4 E4B](https://ollama.com/library/gemma4) through [Ollama](https://ollama.com) | Wording, connections, key points, picture scenes, principles in documents | Model: Apache 2.0 |
| [BGE-M3](https://ollama.com/library/bge-m3) through Ollama | Finding ideas by meaning, the closest principles, repeats and main ideas in documents | MIT |
| [Apache PDFBox](https://pdfbox.apache.org) | Reading PDF files | Apache 2.0 |
| [jsoup](https://jsoup.org) | Reading EPUB and Word files | MIT |
| [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp) | Running the image model | MIT |
| FLUX.2 klein **4B** and Qwen3 4B | Pictures | Apache 2.0. Do not switch to FLUX.2 klein 9B: its licence forbids commercial use |
| Bach recordings by Kimiko Ishizaka | Music | CC0 1.0; sources in [`README.txt`](../frontend/public/music/README.txt) |
| [Wikipedia](https://en.wikipedia.org) and [Wikiquote](https://en.wikiquote.org) | Profiles, quote of the day, facts in answers | CC BY-SA. Keep the credit and licence line on every profile and answer |
| [Tavily](https://tavily.com), optional | Searching the whole web | Each user's own key. Check its terms before offering it in a product |
| [ElevenLabs](https://elevenlabs.io), optional | A more natural voice | Each user's own key. Recordings from the free plan may not be used commercially |

When distributing the app:

- Keep the licence texts of the models and the engine with it.
- Put the app's name and a contact address in `knowledge.research.user-agent` in `application.yml`, as Wikimedia asks, and check its request limits.
- Never include an ElevenLabs or Tavily key.
