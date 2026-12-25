# Where the questions come from

| File | What's in it | How it was checked |
|---|---|---|
| `made.tsv` | About 12,200 made from open data | Each one had to be backed up by a Wikipedia article, as below |
| `facts-*.txt` | 76 tables of facts written for Quid, about 2,300 questions | About 600 against published datasets, and all of them against Wikipedia. The ones it couldn't match were read one by one |
| `written.txt` | About 270 written for Quid | The same |
| `facts-easy.txt`, `easy.txt` | About 900 written for Quid that anybody in the family might know | Looked up in the Simple English Wikipedia. The ones it doesn't spell out were read one by one, with their wrong answers |
| `checked.tsv` | About 500 from OpenTriviaQA, some reworded | The same |
| `levels.tsv` | How hard the others are. The easy files are all easy | |
| `sets.tsv` | About 860 to put in order and 950 to pair up | Made from facts in the other files, so they're as reliable as those are. About 50 easy ones to put in order were written by hand |
| `speak.py` | How to say names and numbers that aren't said the way they're written | |

`build.py` also decides which questions can be asked in which ways. The last column of `made.tsv` says whether one works as
true or false (`f`), typed (`t`) or on a slider (`y`). Something can only be typed if there's one short name for it, and
answers that are spelt nearly the same as another real one (Iran and Iraq) have to be spelt properly.

If Quid says a name wrongly when it's hands-free, spell it the way it sounds in `SAY`, near the top of `speak.py`.

## How the ones in made.tsv were made

1. **Made from data.** Either a dataset gave the fact (who wrote a book, an element's symbol, who sang a hit), or the opening
   lines of a Wikipedia article did (who painted it, which war the battle was in, where a dish is from).
2. **Backed up.** A fact from a dataset was only kept if the English Wikipedia (the November 2023 export) says the same in the
   right place. For who wrote a book, its article has to call it a book and name that author near the start. About four
   in ten were thrown away here. The exceptions are flags, areas, internet endings, sums, Roman numerals and
   the meanings of words, which are right by their own data.
3. **No second right answer.** A question went if a wrong option could also be right: titles that two works share, cover
   versions, people known for two of the options, seas inside other seas.
4. **Read.** The kinds most likely to go wrong were read in full and the rest in samples. In a last random sample of 220 from
   the whole set, one marked answer was arguable and none was plainly wrong.

So a few mistakes are bound to be left in 18,000. If you find one, please open an issue.

**Levels** are a judgement, not a measurement. They come from how well known the subject is: the length of its articles in the
full and the simple English Wikipedia, page views, ratings, votes or how common a word is. Knowing of something isn't the same as
knowing the answer, though, so every one that had come out as easy was then read, and only one in four stayed there.

## Credits and licences

The questions are shared under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). Rows about countries were
made from mledoze/countries, so the Open Database License covers those as a database.

| Source | Used for | Licence |
|---|---|---|
| [Wikipedia](https://en.wikipedia.org) (`wikimedia/wikipedia` on Hugging Face) | Facts and checking | CC BY-SA |
| [OpenTriviaQA](https://github.com/uberspot/OpenTriviaQA) | The questions in `checked.tsv` | CC BY-SA 4.0 |
| [goodbooks-10k](https://github.com/zygmuntz/goodbooks-10k) | Books | CC BY-SA 4.0 |
| [mledoze/countries](https://github.com/mledoze/countries) | Countries | Open Database License |
| [Periodic-Table-JSON](https://github.com/Bowserinator/Periodic-Table-JSON) | Elements | CC BY-SA 3.0 |
| [TidyTuesday](https://github.com/rfordatascience/tidytuesday) | Songs, albums, sport, Eurovision | CC0 for the repo |
| [GeoNames](https://www.geonames.org) | Cities | CC BY 4.0 |
| [WordNet 3.1](https://wordnet.princeton.edu) | Meanings of words, animals and plants | `WORDNET-LICENSE.txt` |
| [Pantheon](https://pantheon.world) | People | See their site |
| [TMDB](https://www.themoviedb.org) | Films | This product uses TMDB data but isn't endorsed or certified by TMDB |
| [OurAirports](https://ourairports.com), [corpora](https://github.com/dariusk/corpora) | Airport codes, words for animals | Public domain, CC0 |
