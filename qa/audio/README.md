# Internal QA: offline footsteps in replay footage

This is a host-side **failure analysis**, not an APK feature or validated game classifier.
It never uses a microphone, game process, live capture, or user video. The APK does not
package the model, environmental samples, or result files.

The baseline uses Google's [YAMNet audio model](https://developers.google.com/edge/mediapipe/solutions/audio/audio_classifier)
and the original [ESC-50 dataset and license](https://github.com/karolpiczak/ESC-50).
Run in an empty scratch directory with Python 3.12, NumPy, LiteRT and FFmpeg.
Supply the pinned ESC-50 metadata as `esc50.csv` and Google's published float32 model as
`yamnet.tflite`. The script checks SHA-256 for both, pulls the 105 public QA clips from the
pinned upstream revision, and saves only numeric scores and source IDs to `scores.csv`
in that directory. Preserve upstream licensing; do not redistribute samples in the app.
The model source is the official MediaPipe asset
`https://storage.googleapis.com/mediapipe-models/audio_classifier/yamnet/float32/latest/yamnet.tflite`.
Audio clips and their scores never need to be uploaded for this comparison.

## Observed baseline

Sampling covers all five folds: 25 footsteps, 80 clips covering eight kinds of non-footstep
environmental sound. The score is the maximum of overlapping 975 ms windows.
The fixed grid is diagnostic, not a deployment threshold.

| Score gate | Footstep clips marked | Other clips falsely marked | Equal-level mixed footstep clips marked |
|---|---:|---:|---:|
| 0.05 | 21/25 | 4/80 | 16/25 |
| 0.20 | 19/25 | 1/80 | 10/25 |
| 0.35 | 16/25 | 0/80 | 9/25 |
| 0.50 | 16/25 | 0/80 | 8/25 |

The mixtures combine prerecorded examples with real background clips at fixed RMS
ratios. They are not representative gameplay and contain no validated shooter
ground truth. Fireworks caused the observed set's false positives at the low gates.
No direction, player count, gunfire result, latency, or on-device accuracy was tested.
Do not enable automatic footstep labeling from this model alone. The next useful test
is a separately annotated set of consented, after-match replays, with held-out scenes
and independently timestamped gameplay footstep cues, non-footstep transients, overlapping
voice and other background audio. The reference montage is not a test set.
