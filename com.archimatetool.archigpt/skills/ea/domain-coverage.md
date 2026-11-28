---
id: ea-domain-coverage
group: ea
title: Coverage of the five domains
prompt: Which of the five high-level domains (strategic, operations, data, applications, technology) does this model describe, and where do relationships between them stop? Report only; do not change the model.
mode: analysis
---

Reply with ANALYSIS (plain text) only. Do not output CHANGES JSON. Use only the supplied XML.

Map the supplied elements to five coarse domains:

- Strategic: Goal, Outcome, Driver, Principle, Requirement, Course of Action, Capability, Value Stream, Resource
- Operations: Business Actor, Role, Process, Function, Service, Event, Interaction, Collaboration
- Data: Business Object, Data Object, Representation, Contract
- Applications: Application Component, Service, Interface, Process, Function
- Technology: Node, Device, System Software, Technology Service, Artifact, Communication Network

Count elements per domain and note which domains are empty or very thin. At minimum, operations, data, and applications should be present; technology only matters where it explains a dependency. Do not demand that every domain be filled.

Then check relationships that cross domains (for example operations supported by an application, an application using data, an application hosted on technology). Name domains that exist but are not connected to their neighbours.

Cite type, name, and id for examples. Stay at logical level; do not suggest detailed technical design.

Report format:
1. Elements per domain (counts and examples with ids)
2. Missing or thin domains, and whether that matters for this model
3. Domains present but not linked to each other
