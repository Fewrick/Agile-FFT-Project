# FFT + signal processing + inverse-FFT
Repository for the DTU Agile Hardware Design course [Agile Hardware Design [02203]](https://lifelonglearning.dtu.dk/compute/enkeltfag/agil-hardwareudvikling/), containing the project files for group 10.

## Table of Contents

- [Introduction / Motivation](#introduction--motivation)
- [Features](#features)
- [System Overview](#system-overview)
- [Build and Run](#build-and-run)
- [Using the Board](#using-the-board)
- [Project Structure](#project-structure)
- [Design and implementation](#design-and-implementation)
- [Testing](#testing)
- [Results](#results)
- [Future Work](#future-work)

## Introduction / Motivation 
We wanted to explore how digital signal processing could be implemented directly in hardware. We were interested in how an FFT algorithm works, because it gives an interesting way to break sound into frequency components.  We wanted to work with the whole process of using an FFT to  break down an audio clip, filtering specific selected frequencies, and applying an inverse FFT to reconstruct the clip. Thus learning how signal and music processing works when implemented in hardware. 

The idea is to generate any FFT (Fast Fourier Transform) in hardware from configurable design parameters such as the input size and the amount of stages. This would take some short sound clip and turn it into the frequency domain. In order to see some change to our signal, we plan to add some simple signal processing in the form of a filter (e.g. filtering low frequencies). Afterwards, we apply inverse-FFT to get the signal back into the time domain, such that we can output the processed signal on a small speaker.

### Authors:
- Marilouise Arbøl - (s214401)
- Sebastian Holdt - (s235475)
- Mads Pedersen - (s235472)
- Frederik Lauritz Udby - (s224781)
- Robert Yoo - (s253067)

## Features
The projects central feature is a parameterized, hardware-based audio pipeline that demonstrates how FFT analysis, frequency filtering, and inverse transformation can be combined to process sound. The most important features are listed below. (Not ordered by importance)
- **Configurable FFT size and sample width:** Transform length and input width are design parameters. The transform supports sizes that are powers of two; the integrated audio design defaults to 32 samples and 8-bit input.
- **Forward FFT:** Converts a frame of real audio samples into complex frequency-domain data using a radix-2 FFT.
- **Inverse FFT:** Converts the filtered frequency-domain data back into time-domain samples. 
- **Frequency-domain filtering:** A 16-bit mask controls which groups of frequency bins pass through and which are zeroed. The bin mapping accounts for the FFT's mirrored spectrum.
- **Complete audio-processing chain:** The integrated design captures a block of audio, runs the FFT, applies the filter, performs the inverse FFT, and makes the processed samples available for playback. 
- **Microphone input:** Accepts a PDM microphone signal, decimates it to PCM samples, and captures samples for processing.
- **Frame interpolation:** Overlapping IFFT frames are crossfaded with linear interpolation before playback. Each processing pass starts with fresh interpolation history.
- **Speaker output:** Outputs processed audio through a PWM speaker interface.
- **Hardware generation and testing:** The chisel design can generate Verilog, and the repository includes tests for transform behavior, filtering, audio I/O, and top-level integration. 

### Current Limitations

- AudioTop currently requires 8-bit PCM, a 100 MHz system clock and a 12.5 kHz sample rate.
- The microphone uses rectangular averaging for decimation, which provides limited anti-aliasing attenuation.
- Integer coefficient quantization and truncation reduce reconstruction precision. IFFT output narrowing wraps on overflow rather than saturating.
- The current mirrored frequency-band mapping uses `N - 1 - k` instead of the conjugate partner `(N - k) % N` at band boundaries.
- Processing is block-based rather than continuous streaming. Frames are rectangular; crossfading does not implement a full windowed overlap-add filter.
- Full-size hardware audio quality is not established by the small-frame integration tests alone.

## System Overview

![AudioTop system overview showing capture, overlapping FFT processing, and playback](figures/system-overview.svg)

Generated output directories (`generated/`, `target/`, `test_run_dir/` and
`vivado/build/`) are omitted from the project structure below.

## Build and Run

### Prerequisites

- **Java 17** and **sbt** to compile the Chisel design and generate Verilog.
- **GNU Make** to use the project build targets.
- **Python 3** with the packages in `requirements.txt` for waveform generation and co-simulation.
- **Verilator** and a C++ compiler for tests that use native simulation. CI uses Verilator 5.044 and Clang.
- **AMD Vivado** on the command line and a **Nexys A7-100T** board for FPGA builds and programming. Vivado is not required for Scala compilation or Verilog generation.

Run the following commands from the repository root:

```bash
python3 -m pip install -r requirements.txt
```

### Compile and generate Verilog

Compile the Scala and Chisel sources:

```bash
sbt compile
```

Generate the microphone-to-speaker audio design:

```bash
make rtl TOP=AudioTop
```

Generated files are written to `generated/`. The defaults are 32 samples and an 8-bit sample width. Override them when generating the design, for example:

```bash
make rtl TOP=AudioTop SAMPLES=64 WIDTH=8
```

`SAMPLES` must be a power of two and at least 2. The supplied AudioTop FPGA constraints are for an 8-bit output, so use `WIDTH=8` with those constraints.

AudioTop uses 50% frame overlap by default (`OVERLAP_SAMPLES=SAMPLES/2`).
Frames advance by `SAMPLES - OVERLAP_SAMPLES`; the blended head of each frame
replaces the preceding frame's tail. Partial final frames are zero-padded for
processing and trimmed when stored, preserving the recording length. Use
`OVERLAP_SAMPLES=0` to disable interpolation. Otherwise, overlap must be a power
of two from 2 through `SAMPLES/2`; use zero for a two-sample transform.
For example:

```bash
make rtl TOP=AudioTop SAMPLES=1024 OVERLAP_SAMPLES=512
make rtl TOP=AudioTop SAMPLES=1024 OVERLAP_SAMPLES=0
```

With overlap enabled, frames advance by `SAMPLES - OVERLAP_SAMPLES`. The blended head of each new frame replaces the preceding frame's tail. A partial final frame is zero-padded during loading and trimmed during storage, preserving the recording length. A two-sample transform requires `OVERLAP_SAMPLES=0` because the default overlap of one sample is unsupported.

The default Makefile top is `UartTop`, which currently instantiates `EmptyDsp`, not the FFT/filter/IFFT pipeline.

### Build and program the FPGA

With Vivado available on `PATH`, generate the audio design and build a bitstream for the Nexys A7-100T:

```bash
make fpga TOP=AudioTop
```

The bitstream is written to `vivado/build/fft.bit`. Connect the board and program the already-built bitstream on Linux with:

```bash
make fpga-flash
```

This programming target uses Vivado's hardware server; ensure the board is detected and the server is available. The board constraints assign reset to the center button, capture start to the up button, and the 16 filter-mask bits to the switches. A switch set to 1 passes its mapped frequency bins; 0 suppresses them. Set the switches before requesting processing. The mask is latched at the start of each processing pass. Physical button mappings should be checked against the board constraints.

### Run the tests and co-simulation

Generate the default sine input and run the test suite:

```bash
make sine PYTHON=python3
sbt test
```

To generate an FFT comparison plot using the default 32-sample input:

```bash
make image PYTHON=python3
```

The plot is saved as `co-simulation/fft_comparison.png`. The comparison test currently requires `SAMPLES=32`.


## Using the Board

### Buttons and Filter Switches

The controller accepts three independent button requests:

| Logical input | Function |
| --- | --- |
| `start` | Capture a new recording |
| `process` | Filter the original recording using the selected mask |
| `output` | Play the processed recording, or the original if no processed recording exists |
| `reset` | Reset the controller and status |

Each filter switch selects a frequency band. A value of 1 passes the associated bins; a value of 0 suppresses them. The physical button and LED pin assignments are defined in the board's XDC constraints.

### Status LEDs

| `streamOut` bit | Status |
| --- | --- |
| 0 | A recording is available |
| 1 | A processed recording is available |
| 2 | Speaker playback is active |
| 3–7 | Unused (zero) |

### Capture, Process and Playback

1. Press the capture button and wait until the recording-available indicator is set.
2. Set the desired frequency mask.
3. Press the process button and wait until the processed-recording indicator is set.
4. Press the playback button to listen to the processed audio. Playback before processing uses the original recording.

Requests received while another operation is active are ignored rather than queued.

### Reprocessing an Existing Recording

Change the filter switches and request processing again. Each processing pass reads the original recording, writes into a separate processed memory and clears the retained interpolation history. It does not repeatedly filter the previous output.

## Project Structure

```text
Agile-FFT-Project/
├── .github/
│   ├── actions/                 # Shared Python and hardware setup actions
│   └── workflows/               # CI and regression workflows
├── src/
│   ├── main/
│   │   ├── resources/           # Verilog PDM microphone deserializer
│   │   └── scala/
│   │       ├── arithmetic/      # Fixed-point division and linear interpolation
│   │       ├── audioIO/         # Microphone, PCM conversion and PWM playback
│   │       ├── buffer/          # Frame loading and storage
│   │       ├── cosimulation/    # Scala software FFT reference models
│   │       ├── dsp/             # FFT/filter/IFFT pipeline and DSP interfaces
│   │       ├── fft/             # Sequential and combinational FFT/IFFT, and DFT
│   │       ├── filter/          # Frequency-bin masking
│   │       ├── interfaces/      # Complex samples and streaming interfaces
│   │       ├── timing/          # Sample-rate tick generation
│   │       └── top/             # Audio and UART top-level modules
│   └── test/scala/
│       ├── arithmetic/          # Arithmetic tests
│       ├── audioIO/             # Capture and playback tests
│       ├── buffer/              # Frame-transfer tests
│       ├── cosimulation/        # Reference-model and generated-data checks
│       ├── dsp/                 # DSP pipeline tests
│       ├── fft/                 # Transform and streaming tests
│       ├── filter/              # Frequency-mask tests
│       ├── timing/              # Sample-rate timing tests
│       ├── top/                 # Top-level integration and configuration tests
│       └── util/                # Shared test helpers and reference utilities
├── figures/                     # System overview SVG and editable draw.io diagram
├── co-simulation/               # Python signal generation, FFT comparison and plots
├── vivado/
│   ├── constraints/             # Nexys A7 pin and timing constraints
│   ├── scripts/                 # Build, simulation, reporting and programming Tcl
│   ├── config.mk                # FPGA build configuration
│   └── Makefile                 # Vivado flow targets
├── Sprints/                     # Sprint plans and meeting notes
├── lab4/                        # Separate lab build configuration
├── project/build.properties     # sbt version
├── build.sbt                    # Scala, Chisel and test dependencies
├── Makefile                     # RTL generation, simulation and FPGA targets
├── requirements.txt             # Python dependencies
├── uart-audio-processor.py      # UART audio processing utility
├── uart-communicator.py         # UART communication utility
└── README.md
```

## Design and implementation

### Audio capture and input buffer

The microphone continuously generates PCM samples. `AudioTop` stores samples only in its `Capture` state and advances the recording address when the microphone asserts its write-enable signal. Capture ends after `recordingSamples` valid samples have been stored.

### PDM-to-PCM Conversion
The onboard microphone represents sound using **Pulse Density Modulation (PDM)**. A stream of single bits in which the density of ones reflects the signal's amplitude. The FFT operates on numerical samples, so the microphone data must first be converted to **Pulse Code Modulation (PCM)**.

The `Microphone` module connects two stages. First, the Verilog `PdmDes` module generates the microphone clock, samples the incoming stream, and collects it into 16-bit words. each word is passed to the Chisel `PCM` module along with a *valid* signal. 

The `PCM` module counts the ones in ten consecutive words, giving one count for every 160 PDM bits. It then subtracts the midpoint of 80, so an equal number of ones and zeroes represents zero amplitude. Counts above or below that midpoint then represents positive and negative values. Finally, the result is scaled into a signed 8-bit sample, and a *valid* signal indicates when that sample is ready to be stored for processing. 

This reduction from 160 PDM bits to one PCM sample is called *decimation*. With the microphone clock running at approximately 2 MHz, it produces samples at approximately 12.5 kHz. The resulting block of PCM samples can then be passed to the FFT. 

**(For a more in-depth/detailed description of the different modules that make up this functionality, imagine that we have a separate readme file located near the files)**
 
### Recording Memory and Frame Transfers

#### Original and Processed Recording Memories

`AudioTop` contains two independent synchronous memories, `recordingMem` and `processedMem`, each holding `recordingSamples` signed 8-bit values. Both are annotated for block RAM inference and use one read and one write port. Only capture writes the original recording. All processing results are written to the processed memory.

#### Frame Loading and Storage

`FrameLoader` reads samples at `frameStart + index` from the original recording and writes them at local address `index` in the DSP input buffer. `FrameStore` performs the reverse transfer from the DSP output buffer into the processed recording. Both align addresses and enables with the one-cycle synchronous read latency and drain the final response before asserting completion. The loader pads out-of-range samples with zero; the store trims writes at the original recording boundary.

### FFT

#### Sequential Radix-2 Architecture
We are using fixed-point integer arithmetic to represent fractions as whole integers, scaled to a fixed radix of 2. This is useful for hardware with limited memory and compute as it avoids expensive floating-point units (FPU) and constant step spacing.

#### Butterfly operations
The butterfly operation is the basic calculation used in the Radix-2 FFT and IFFT. A single operation combines two complex values and produces two new values. For two complex inputs **A** and **B**, a butterfly first multiplies **B** by a complex coefficient called the *twiddle factor* **W**. It then adds and subtracts the result.
**Math is here**
$$T = W*B, Y_0 = A + T, Y_1 = A-T$$
The twiddle factor controls how the frequency-domain parts are combined. For the inverse FFT, it has the form: 
**Math is here**
$$W=cos(theta)+i*sin(theta)$$
The angle depends on the butterfly's position and the current stage. The Forward FFT uses the opposite sign for the imaginary part. 

### Fixed-Point Arithmetic

#### Sample Widths and Bit Growth

For an input width $w$ and a transform length $N$, each real and imaginary component of the working buffer has width $w+\log_2(N)$. Forward stages grow the effective signed width by one bit per stage. Inverse stages normalize by two instead.

#### Twiddle Factors and Division by 127
Twiddle factors are complex roots-of-unity constants used in Fast Fourier Transform (FFT) algorithms to adjust phase when combining smaller transforms into larger ones. Our Twiddle factors are precomputed to save on hardware.
1. cos/sin are quantized to [-127, 127] using Math.round.
2. Complex multiplication is rescaled by dividing by 127.

#### Rounding, Truncation and Overflow

| Operation                      | Numerical behavior                            |
| ------------------------------ | --------------------------------------------- |
| Twiddle coefficient generation | Rounded to nearest integer using `Math.round` |
| Division by 127                | Truncation toward zero                        |
| IFFT normalization by two      | Truncation toward zero                        |
| Interpolation right shift      | Rounding toward negative infinity             |
| IFFT output narrowing          | Retains the low output-width bits; wraps on overflow |

These operations approximate the mathematical transform. Quantization errors are particularly relevant for quiet audio, and output overflow may introduce audible distortion.

### Frequency-Domain Filter

`BandpassFilter` implements a multiband binary frequency mask. It assigns bins to approximately logarithmically distributed bands using an elaboration-time lookup table. A mask bit selects whether both the real and imaginary components of a bin pass through or are replaced by zero. The filter index advances only when a frequency sample is transferred.

The current implementation mirrors the first half of the band-index table to the second half. This uses the pairing $N-1-k$ rather than the correct conjugate partner $(N-k)\bmod N$. Consequently, bins at some band boundaries may be filtered asymmetrically. This limitation should be corrected in both the hardware and reference model; an all-pass mask is unaffected by the mapping error.

### Inverse FFT
The **Inverse Fast Fourier Transform (IFFT)** combines these frequency components to reconstruct a sequence of time-domain samples. This produces a modified version of the original sound, reflecting the frequencies retained or removed by the frequency-domain filter. 

The audio pipeline uses the `IFFTSeq` module, which receives one complex frequency valie at a time. Each value has a real and an imaginary component (Maybe leave out this, because it would be described earlier), both of which are used in the calculation. The module collects a complete block of values before processing it. This block size is configurable and must be a power of 2. 

`IFFTSeq` uses the same sequential radix-2 core as the forward FFT, configured to perform the inverse transform. The core stores incoming values in bit-reversed order and processes them through a series of butterfly operations. Calculations are spread over multiple clock cycles, with intermediate results stored in memory. The inverse transform uses coefficients with the opposite sine sign to the forward transform and divides results by two at each stage to normalize the output. For a transform of *N* samples, there are Log2(N) stages, so the combined effect is a division by *N*. 

The hardware performs these calculations using signed integers rather than floating-points. The sine and cosine coefficients are scaled by 127 and rounded to integers, and after the multiplication steps, the result is divided by 127 to scale down again. Intermediate values are stored in memory between stages, and divisions truncate toward zero. Therefore the hardware implementation produces a result which is an approximation of the mathematical inverse FFT. 

Once processing is complete, the reconstructed samples are sent out in their original time order using a ready/valid interface. In the audio pipeline, only the real part of each output is stored for the playback. Because the arithmetic uses finite-width integers, rounding and truncation will introduce small differences in the audio returned by the IFFT compared to the original audio sample.

### Frame Overlap and Linear Interpolation

#### Overlapping Frames and Crossfading

For frame length $N$ and overlap $O$, the hop size is $H=N-O$. Consecutive frames start at offsets $0,H,2H,\ldots$ in the original recording. `FFTDsp` retains the previous processed frame's last $O$ samples and blends them with the next frame's first $O$ samples.

For overlap index $i$, previous tail sample $a_i$ and current head sample $b_i$, the crossfade is

$$y_i=a_i+\left\lfloor\frac{i(b_i-a_i)}{O}\right\rfloor,\qquad 0\le i<O.$$

Because $O$ is a power of two, division is implemented by an arithmetic right shift. The current DSP instantiates `LinearInterpolationMul`; a balanced shift-and-add alternative also exists in `LinearInterpolation`.

Two register boundaries surround the interpolation in `FFTDsp`. Addresses, valid bits and sample data advance together, preserving a throughput of one IFFT output sample per clock cycle while adding two cycles before the output memory write. Completion is asserted only when the final pipelined write commits.

#### Interpolation History and Reprocessing

The first frame of every processing pass asserts `firstFrame`, clearing the retained-tail validity. Subsequent frames use the previous frame's unblended tail. With `OVERLAP_SAMPLES=0`, the Scala elaboration conditional excludes the interpolation module and tail buffer entirely; the two output pipeline stages remain.

#### First and Final Frame Handling

The first frame is stored without blending. Each later blended head overwrites the preceding frame's tail at the same global recording addresses. The number of frames for recording length $L$ is

$$F=1+\left\lceil\frac{L-N}{H}\right\rceil.$$

If the last frame extends beyond the recording, its missing inputs are zero-padded and out-of-range output writes are omitted. The final recording length therefore remains $L$ samples.

### Output Buffer and Speaker Interface

`Speaker` reads samples sequentially from the selected recording memory. It prefetches synchronous RAM responses and holds each sample for an exact sample period generated by `SampleRateTick`. At 100 MHz and 12.5 kHz, one audio sample occupies 8,000 system-clock cycles.

Signed PCM is converted to unsigned PWM input by flipping the sign bit. `PWMSpeaker` uses a free-running 8-bit counter to produce an active-low PWM waveform, with an enabled audio output. The playback sample returns to the unsigned midpoint when playback finishes.

### Top-Level Audio Controller

#### State Machine and Frame Scheduling

`AudioTop` coordinates acquisition, frame transfer, DSP processing and playback using a state machine. Processing follows `LoadFrame -> Launch -> WaitForDsp -> StoreFrame`, repeating until the final frame has been stored. Capture, processing and playback are mutually exclusive.

#### Button Synchronization and Request Priority

Each button passes through two synchronization registers followed by rising-edge detection. Requests are accepted only in `Idle`. Simultaneous requests have priority capture, processing, then playback. Requests made during an active operation are not queued. The implementation does not include a dedicated mechanical debounce filter.

#### Filter Mask Latching

The mask is captured when a processing request is accepted and remains constant for every frame in that pass. Switch changes during processing therefore do not modify the recording currently being processed.

## Testing

The project uses **ScalaTest** and **ChiselTest** to simulate hardware modules and check their outputs against expected values. The tests cover individual components, the FFT processing chain, and the top-level audio controller. Some tests use Verilator to simulate the Verilog microphone and integrated hardware.

### FFT and Inverse FFT
#### Sequential transforms
`Radix2SeqTest` checks both the sequential FFT and the inverse FFT with *2, 4, 32, 64,* and *128* samples. Each output's real and imaginary components are compared exactly with a fixed-point Scala software reference model that reproduces the hardware's arithmetic and width handling.

The inputs include zeroes, constant values, positive and negative impulses, alternating values, sine and cosine waves, combined frequencies, and reproducible random data. Multiple frames are processed in sequence to check that the transform returns its input-loading state correctly.

The tests also introduce pauses on the streaming interface. They check that the output remains valid and unchanged while the receiver is not ready, and that input is not accepted while the transform is computing or outputting a frame. For frames without pauses, the expected cycle count is checked.

`IFFTSeqTest` also compares the inverse transform against the software reference for complex inputs. A separate round-trip test sends a 32-sample frame through the FFT and IFFT and checks that the reconstructed real samples are within 2 units of the input and the imaginary components are within 2 units of zero.

#### Combinational transforms
`FFTHardwareTest` checks the combinational FFT using several signals with recognizable frequency-domain results:
- A constant input produces a nonzero DC bin and zero in the other bins.
- An impulse produces an approximately flat spectrum.
- A single-frequency sine wave produces its largest peaks at the expected frequency bin and its mirror.
- Random inputs are compared with the integer software reference, allowing a difference of up to 2 units per real or imaginary component

The combinational inverse FFT is also checked with a DC input and random complex frequency values.

#### Transform memory and arithmetic

`Radix2SeqTest` checks the two half-depth memory banks, their read/write port counts, and conflict-free parity mapping across FFT stages. `Div127Test` checks signed division. `LinearInterpolationTest` and `LinearInterpolationMulTest` exercise boundary and random inputs for transform lengths from 32 to 1024 against an integer reference using floor division.

### DSP Pipeline and Interpolation Tests

`dsp.FFTDspTest` verifies FFT, masking and IFFT against a software reference using 32-sample frames. It also checks overlapping frames, retained-tail interpolation and history reset with several frequency masks. The reference currently reproduces the hardware frequency mapping; agreement alone does not establish mathematically correct conjugate symmetry.

### Recording Buffer and Frame-Transfer Tests

`FrameTransferTest` checks repeated synchronous frame loading and storage at different start addresses, including overlapping and partial frames. It verifies the expected data and addresses, zero padding and trimming.

### Microphone and PCM Conversion Tests

`PCMTest` checks density-to-PCM conversion, invalid-word handling and reproducible random PDM inputs. `PdmBlackBoxTest` and `MicrophoneTest` exercise the deserializer and microphone acquisition, including enable behavior and valid samples.

### Speaker Playback and Sample-Timing Tests

`PlaybackTest` checks sample order, exact sample duration and repeated playback. `SpeakerTest` verifies that PWM duty cycle varies with the sample value and that the audio output is enabled. `SampleRateTickTest` checks sample tick timing.

### Top-Level Integration and Configuration Tests

`AudioTopTest` verifies separate recording memories, capture, frame transfers, non-destructive processing, reprocessing and playback against a reference model. Its functional configurations use eight-point transforms, 24-sample recordings and overlaps of 0, 2 and 4 samples. `AudioConfigurationTest` verifies rejection of unsupported configurations. `UartTopTest` tests the UART path with `EmptyDsp`.

### Co-Simulation and Reference Models

The repository includes floating-point and fixed-point software FFT models, generated waveform inputs and comparison tests. Exact comparison is used where the reference matches RTL arithmetic and width semantics. Tolerance-based comparisons are appropriate when measuring the approximation to an ideal transform or the original input signal.

A passing fixed-point reference comparison is not, by itself, a measure of perceptual audio quality. Full-size reconstruction tests and captured-audio comparisons remain useful additions.

### Continuous Integration

GitHub Actions runs the full Scala and Chisel test suite on pushes to `main`,
pull requests targeting `main`, and manual workflow runs. The shared CI workflow
sets up Python 3.12, Java 17, sbt, and Verilator 5.044 with Clang on Ubuntu 24.04,
then generates the sine-wave test input with `make sine` and runs `sbt test`.
Dependency and tool caches reduce setup time, and outdated pull-request runs are
cancelled automatically.

## Results

### FPGA Resource Utilization

Resource utilization should be reported for a specified FFT size, overlap, target device and tool version. Include LUTs, flip-flops, block RAM and DSP usage from the corresponding Vivado utilization report.

### Timing and Processing Latency

The unstalled sequential-transform latency expected by `SeqTransformTestUtils` is

$$C(N)=2N+\log_2(N)\left(\frac{N}{2}+5\right).$$

This includes input loading, butterfly execution and output streaming for a single transform, not the full AudioTop processing pass.

| FFT size | Expected transform cycles |
| -------: | ------------------------: |
| 32       | 169                       |
| 64       | 350                       |
| 128      | 739                       |
| 256      | 1576                      |
| 512      | 3373                      |
| 1024     | 7218                      |

At 100 MHz, a 1024-point transform takes approximately 72.18 microseconds without stalls. End-to-end processing also includes frame loading, the inverse transform, output pipelining and frame storage.

For the 1024-point audio design with 512-sample overlap on the Artix-7 XC7A100T-1, the supplied routed timing reports show the effect of optimizing the interpolation path:

| Implementation                     | WNS (ns)             | Failing setup endpoints |
| ---------------------------------- | -------------------: | ----------------------: |
| Balanced adder tree                | -0.010               | 2                       |
| Multiplication-based interpolation | approximately +0.440 | —                       |

The last result was reported during hardware development; the corresponding routed timing report should be retained to verify all timing constraints and resource usage.

### Signal and Spectrum Comparisons

The FFT comparison plot can be generated using `make image`. Quantitative full-size audio reconstruction results, selective-filter comparisons and listening-test observations should be added when available.

## Future Work

- Correct the frequency-mask conjugate mapping and add independent symmetry tests.
- Replace IFFT output wrapping with saturation and investigate wider fractional precision.
- Improve PDM decimation with a higher-order anti-aliasing filter.
- Investigate properly normalized windowed overlap-add processing to reduce frame-boundary artifacts.
- Add full-size audio reconstruction tests and compare original and processed recordings.
- Explore parallel butterfly processing and continuous streaming audio.
