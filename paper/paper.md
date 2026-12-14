---
title: 'Med Herb Lens: offline plant identification and on-device classifier training on Android, iOS and the web'
tags:
  - Kotlin Multiplatform
  - Compose Multiplatform
  - plant identification
  - on-device learning
  - continual learning
  - invasive species
  - medicinal plants
authors:
  - name: Trien Phat Tran
    orcid: 0009-0009-8135-9130
    corresponding: true
    affiliation: 1
  - name: Fareed Ud Din
    affiliation: 1
  - name: Ljiljana Brankovic
    affiliation: 1
  - name: Cesar Sanin
    affiliation: 1
  - name: Susan M. Hester
    affiliation: 1
affiliations:
  - name: University of New England, Armidale, NSW, Australia
    index: 1
    ror: 04r659a56
date: 14 December 2026
bibliography: paper.bib
---

# Summary

Med Herb Lens is an open-source app that identifies plants from photos and lets its users train
image classifiers of their own, with all computation on the user's device. One Kotlin
Multiplatform and Compose Multiplatform code base builds the Android app, the iOS app and a web
app that runs in the browser. The app ships a catalogue of 4,799 medicinal plant species drawn
from the GBIF backbone taxonomy [@gbif2023backbone], searchable by Vietnamese, English or
scientific name, and a herb classifier trained by the authors that runs offline.

The Train tab turns the app into a small field tool for building classifiers. A user collects
photos species by species, and the app embeds each photo once with a frozen DINOv2 ViT-S/14
backbone [@oquab2024dinov2], stored with 8-bit weights, and then trains a linear softmax head on
the phone or in the browser. Models are exported as standard `.tflite` files that carry their own
label list, so they run in any LiteRT runtime [@litert], and they can be imported on another
device and trained further there. A Research mode runs continual-learning experiments
(scenarios, strategies and seeds chosen in the app, including replay and streaming linear
discriminant analysis [@hayes2020slda]) and saves every result, the device's measurements and the
trained models in one archive.

# Statement of need

Ecologists, biosecurity officers, herbalists and students often need a classifier for a short
list of local species that general identification apps do not cover well, and they often work
without a reliable network connection. Training such a classifier usually means a workstation,
Python and a GPU, and deploying it to phones means separate native work for each platform. Med
Herb Lens removes both steps: the person who takes the photos trains the model on the same phone,
and the model is usable at once on Android, iOS and the web.

The software also serves researchers who study on-device learning. Results reported for mobile
continual learning are usually measured on one platform or simulated on a desktop. Because Med
Herb Lens runs the same Kotlin training code on three runtimes (the JVM on Android, native code
on iOS and JavaScript in the browser), the same experiment can be repeated across devices and
the differences attributed to the device rather than to the code.

# State of the field

Pl@ntNet [@plantnet] and similar apps identify plants with large server-side models trained on
global data; they do not let a user add species or train a private model. Teachable Machine
[@teachablemachine] trains small classifiers in the browser but does not target phones offline or
continue training a model on another device. Commercial edge platforms train in the cloud and
deploy to devices. The earlier Android-only version of this app [@tran2025medherblens] identified
herbs with a fixed model, and our previous work on incremental learning for Vietnamese medicinal
plants [@tran2024incremental; @tran2026iot] retrained models off the device. Med Herb Lens is, to
our knowledge, the only open-source app that trains and continues training plant classifiers on
Android, iOS and the web from a single code base, with exported models that stay portable. A
fuller comparison with existing tools is in @tran2026mhlv2.

# Software design

The repository is split into Gradle modules: `core/*` for shared logic (data, image decoding,
machine learning, design system) and `feature/*` for screens, all written in common Kotlin, with
thin platform modules `androidApp`, `iosApp` and `webApp`. The backbones run in LiteRT 1.4.2 on
Android and iOS and in LiteRT.js in the browser, behind one Kotlin interface. Everything that
follows the backbone (the linear head, its optimiser, early stopping, replay buffers and the
continual-learning strategies) is plain common Kotlin, so it is identical on every platform.

Two design choices keep training practical on a phone. First, the backbone is frozen and each
photo is embedded once, when it is added; only the 384-value embeddings are kept, so retraining
after adding photos or species does not touch the backbone again. Second, the trained head is appended to the
backbone's graph to form a standalone `.tflite` file, with the head's weights and a small replay
set stored alongside it, which lets another device resume training without the original photos.
The DINOv2 backbone (22.8 MB) is downloaded on first use rather than bundled.

The app's catalogue, herb model and translations (the interface is available in 60 languages)
are published separately from app releases, so content can change without a store update.
Continuous integration runs unit, screenshot and iOS simulator tests and builds the web app on
every pull request.

# Research impact statement

The Train tab and Research mode were used to study on-device continual learning for 21 plant
species, 19 of which are listed as invasive in the United States Register of Introduced and
Invasive Species [@simpson2022usriis], from 7,266 smartphone photos taken in Vietnam and
Australia [@tran2026dataset]. Models trained on one phone's photos and tested on the other phone's
photos reached about 96% accuracy with the DINOv2 backbone, against 70% to 80% for MobileNetV3
backbones, and the three platforms agreed within about one to two percentage points for the
same seed. Embedding one photo took about 110 ms on an iPhone 17 Pro Max, 880 ms on a Redmi Note
12 and 190 ms in Chrome on a MacBook with an M4 chip [@tran2026invasive]. The raw results,
analysis scripts and deployed model are archived [@tran2026results]. The app also produced the
measurements for a benchmark of mobile vision transformers [@tran2026latency] and draws on the
Viet Medi Species dataset [@tran2026vietmedi]. The app is published on Google Play, the App
Store and the web.

# AI usage disclosure

Version 1 of the app (Android only, developed from 2022) was written by the first author without
AI coding tools. Version 2, which moved the app to Kotlin Multiplatform and added on-device
training, model export, Research mode and the web app, was built with Claude Code (Anthropic),
running Claude Opus 5 and then Claude Opus 5.5. The first author kept the requirements, the
architecture and module structure, the choice of libraries and the data and model formats, and
the tool implemented these on written instruction: application code in the shared and platform
modules, the Swift and JavaScript bridges, tests, the continuous integration and release
workflows, the exported Python scripts and parts of the documentation. Of the 455 commits in the
repository at the time of writing, 218 were made with its help. The machine translations of the
interface into 58 languages were produced with the same tool. Every change went through a pull
request that had to pass the automated tests on the JVM, Android, the iOS simulator and the web,
and was reviewed and merged by the first author, who also tested the app on Android, iOS and web
devices. A first draft of this paper was prepared with Claude Code (Claude Opus 5.5) from the
repository and the authors' publications; the authors checked every number against the
repository and the cited papers and revised the text. No AI tool collected or labelled photos,
generated data or measurements, or selected the results reported. The authors reviewed, edited
and validated all AI-assisted output, made the core design decisions and take full
responsibility for the software and the paper.

# Acknowledgements

This work was supported by an Australian Government Research Training Program (RTP) scholarship
to the first author, administered by the University of New England. We thank Bi Van Tran, a
traditional medicine practitioner and herbalist in Vietnam, for checking the identifications of
the plant species photographed for the invasive plant study, and the participants of the 2024
focus group, whose suggestions shaped version 2 and led to the Train tab.

# References
