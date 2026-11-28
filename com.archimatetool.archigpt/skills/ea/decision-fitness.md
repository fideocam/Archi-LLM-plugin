---
id: ea-decision-fitness
group: ea
title: Is this view fit for decisions?
prompt: Is the selected view (or the model, if no view is selected) clear, at the right level of detail, and useful for a decision? Review it against a short quality checklist. Report only; do not change the model.
mode: analysis
---

Reply with ANALYSIS (plain text) only. Do not output CHANGES JSON. Use only the supplied XML.

Review the view in scope (or the whole model if none) with these questions. Answer each in one or two sentences, citing element or view names and ids:

1. Purpose: does the view name or documentation say what it is for? If not, say so; do not guess.
2. Decision link: is it connected to a Goal, Driver, Requirement, Capability, or project-like element that a decision could hang on?
3. Level of detail: is it coarse and logical, or does it mix in technical detail, or too many elements to read? Give the element count.
4. Relationships: are the important relationships between operations, data, and applications visible, or are there isolated elements?
5. Understandability: are names plain, consistent, and free of unexplained abbreviations?
6. Ownership: is a responsible actor or role visible for the main elements?
7. Maintainability: are there duplicate names or near-duplicates that would be hard to keep current?
8. Overall: does it help understand complexity or manage change?

Mark each as clear, partial, or weak. If several are weak, recommend the simplest fixes first (for example remove detail, name the purpose, add the missing link). Stay proportionate; a small view needs a short answer.

Report format:
1. Checklist (one line per question with verdict)
2. Main weaknesses
3. Simplest improvements
