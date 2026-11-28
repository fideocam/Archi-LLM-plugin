---
id: ea-missing-ownership
group: ea
title: Elements without a clear owner
prompt: Which core elements (processes, services, capabilities, applications, data) have no responsible actor or role? Report only; do not change the model.
mode: analysis
---

Reply with ANALYSIS (plain text) only. Do not output CHANGES JSON. Use only the supplied XML.

Ownership means a Business Actor or Business Role connected to the element by Assignment (or, where the model uses it, Association) so that someone is visibly responsible.

First find core elements (Business Process, Business Function, Business Service, Capability, Application Component, Business Object, Data Object) that already have an owner. That is the convention. Give examples with ids.

Then list core elements of the same types, on the same view or in the same folder if no view is in scope, that have no actor or role connected. Prioritise applications and data, since unowned applications and information are the usual maintenance risk.

If no element in the model has an owner, say ownership is not modelled and stop. Do not require ownership for every element, and do not invent actors.

Cite type, name, and id. Mention practical consequence briefly (who would decide or maintain this?) without prescribing an organisation.

Report format:
1. Ownership convention found (examples with ids)
2. Core elements with no owner
3. Not applicable (if ownership is never modelled)
