# Write, generate, stitch, and frame-check AI video

Adapted in original wording from the structured-prompt and frame-check idea
in masonmosen/muse-video-prompt-skill (MIT, inspected 2026-12-18). No
upstream script, reference, case, or personal default is included.

## Prompt structure

Write each generation prompt with explicit fields, in the user's language
unless the generator works better otherwise:

- duration and aspect ratio, plus a one-line scene statement;
- subject: age range, appearance, clothing, and hair in concrete terms;
- setting: place, time, light, and mood;
- timed beats across the segment, not a single static description;
- camera: shot size, position, movement, and movements to avoid;
- sound: ambience, effects, and dialogue with language and delivery;
- reference scope: exactly which element a reference image governs
  (person, clothing, or setting), never an unqualified "use this";
- exclusions: deformation, extra people or limbs, text, logos, camera
  appearing in frame, and any failure seen in earlier attempts.

Show the user the prompt before spending a generation when they asked to
approve it, and pass an approved prompt through unchanged. State capability
limits up front: face and identity continuity across segments is not
guaranteed, and a reference likeness is a steer, not a promise.

## Longer pieces

- Split by beats into segments within the generator's per-call limit; each
  segment prompt covers only its own beats and repeats the subject and
  setting anchors verbatim, because rewording anchors is the usual cause
  of a changed face or room.
- Continue from the previous segment's snapshot or resume handle when the
  tool offers one; otherwise restate the closing frame as the opening
  state.
- Keep segment files, stitch losslessly where codecs match, and deliver
  both the joined piece and the segments.

## Verify before delivery

- Extract frames spread across each segment (for example with ffmpeg at
  evenly spaced timestamps) and actually look at them: subject, setting,
  beat order, camera, and exclusion failures. Report what matched, what
  drifted, and the likely cause; an unviewed video is never "fine".
- Audio, lip sync, and motion smoothness cannot be verified from frames;
  name them as user-check items instead of implying they passed.
- If generation is unavailable (region, quota, tool error), say so with
  the error and deliver the finished prompt and segment plan as the
  fallback, not a description of a video that does not exist.
- Record each attempt that teaches something: prompt anchors, result,
  drift, and the exclusion or anchor change for next time.
