# Exercise seed sources

Raw source files for the Pewceps exercise library. `tool/exercise-seed/build.py` reads them and writes the merged seed that
ships in the app. Nothing here ships in the APK.

| Source | Version | What |
|---|---|---|
| RepDB free tier (https://github.com/RepDB/exercise-dataset) | commit `240f802`, 2026-11-27, release "RepDB Free 708, November 2026" | `repdb/exercises.json` (708 exercises), `repdb/flat/` (1,231 flat WebP illustrations, 512 px), licence and attribution files |

## Rules for these files

- **RepDB's licence** allows use inside an app with attribution. It forbids republishing the dataset or a derived dataset,
  so the RepDB files are not in this public repo. Add them locally to build the seed, and add the credit link
  "Exercise data by RepDB (repdb.co)" to any release that ships RepDB data.
- Do not use RepDB images as input to generative models (licence term 5).
- To update a source: replace the files, change the version in this table, rerun `build.py`, review the diff of the seed.
