# CSEntry Milsat documentation

Mintlify site for the Milsat map variant of CSEntry: a user guide for the people who add cases with it and the people who prepare forms for them. It uses the same layout as the LOCI docs.

## Run it locally

```bash
npm i -g mint
cd milsat-docs
mint dev
```

That serves the site on `http://localhost:3000`. If the port is taken, `mint dev --port 3001`.

```bash
mint broken-links   # internal links that go nowhere
mint validate       # strict build check
```

## Layout

```
docs.json               navigation, theme, colours
index.mdx               what CSEntry Milsat is and what you need before you start
using-the-app.mdx       the whole flow for adding a case, step by step
frames.mdx              set, add, change and remove the frames of a form
form-setup.mdx          what the form receives, milsat.json, getting a form onto the phone
troubleshooting.mdx     every message the map shows, and other problems
images/                 the screenshots used in the pages
logo/, favicon.svg      branding
```
