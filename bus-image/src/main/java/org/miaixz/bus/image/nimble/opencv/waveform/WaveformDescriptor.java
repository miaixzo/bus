/*
 ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~
 ~                                                                           ~
 ~ Copyright (c) 2015-2026 miaixz.org and other contributors.                ~
 ~                                                                           ~
 ~ Licensed under the Apache License, Version 2.0 (the "License");           ~
 ~ you may not use this file except in compliance with the License.          ~
 ~ You may obtain a copy of the License at                                   ~
 ~                                                                           ~
 ~      https://www.apache.org/licenses/LICENSE-2.0                          ~
 ~                                                                           ~
 ~ Unless required by applicable law or agreed to in writing, software       ~
 ~ distributed under the License is distributed on an "AS IS" BASIS,         ~
 ~ WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.  ~
 ~ See the License for the specific language governing permissions and       ~
 ~ limitations under the License.                                            ~
 ~                                                                           ~
 ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~
*/
package org.miaixz.bus.image.nimble.opencv.waveform;

import org.miaixz.bus.image.Builder;
import org.miaixz.bus.image.Tag;
import org.miaixz.bus.image.galaxy.data.Attributes;
import org.miaixz.bus.image.galaxy.data.Sequence;
import org.miaixz.bus.opencv.waveform.WaveformSampleInterpretation;

/**
 * Describes the samples and encoding of one waveform sequence item.
 *
 * @author Kimi Liu
 */
public final class WaveformDescriptor {

    /**
     * Maximum significant sample width supported by T.261 waveform coding.
     */
    public static final int T261_MAX_BITS_STORED = 24;

    /**
     * Number of interleaved channels in each sample row.
     */
    private final int channels;
    /**
     * Total sample rows per channel, excluding padding bytes.
     */
    private final long numberOfSamples;
    /**
     * Sampling frequency in hertz, with the dataset value used when the stream omits it.
     */
    private final double samplingFrequency;
    /**
     * Allocated width of one native waveform sample in bits.
     */
    private final int bitsAllocated;
    /**
     * Significant sample width across the channels of the multiplex group.
     */
    private final int bitsStored;
    /**
     * Native sample width and signedness described by the DICOM item.
     */
    private final WaveformSampleInterpretation interpretation;
    /**
     * Optional display label of the multiplex group.
     */
    private final String label;

    /**
     * Validates the channel count, sample width and frequency of a waveform multiplex group.
     *
     * @param channels          number of interleaved channels in each sample row
     * @param numberOfSamples   sample rows per channel, excluding padding bytes
     * @param samplingFrequency sampling frequency in hertz, or zero when unspecified
     * @param bitsAllocated     sample container width in bits: 8, 16 or 32
     * @param bitsStored        significant sample width in bits; zero selects the codec default where supported
     * @param interpretation    signedness and allocated width of native waveform samples
     * @param label             optional multiplex group label
     * @throws NullPointerException     if a required waveform configuration value is null
     * @throws IllegalArgumentException if waveform arguments or codec parameters are outside their supported ranges
     */
    public WaveformDescriptor(int channels, long numberOfSamples, double samplingFrequency, int bitsAllocated,
            int bitsStored, WaveformSampleInterpretation interpretation, String label) {
        if (interpretation == null)
            throw new NullPointerException("interpretation");
        if (channels <= 0)
            throw new IllegalArgumentException("Number of Waveform Channels must be positive");
        if (numberOfSamples < 0)
            throw new IllegalArgumentException("Negative Number of Waveform Samples");
        if (!Double.isFinite(samplingFrequency) || samplingFrequency < 0)
            throw new IllegalArgumentException("Invalid Sampling Frequency");
        if (bitsAllocated != interpretation.bitsAllocated())
            throw new IllegalArgumentException("Waveform Bits Allocated " + bitsAllocated
                    + " does not match Waveform Sample Interpretation " + interpretation);
        if (bitsStored <= 0 || bitsStored > bitsAllocated)
            throw new IllegalArgumentException("Waveform Bits Stored must be 1.." + bitsAllocated);
        this.channels = channels;
        this.numberOfSamples = numberOfSamples;
        this.samplingFrequency = samplingFrequency;
        this.bitsAllocated = bitsAllocated;
        this.bitsStored = bitsStored;
        this.interpretation = interpretation;
        this.label = label;
    }

    /**
     * Reads and validates multiplex group metadata while preserving the dataset's original decimal-string
     * representation.
     *
     * @param item DICOM Waveform Sequence item for one multiplex group
     * @return validated waveform group metadata
     */
    public static WaveformDescriptor of(Attributes item) {
        int channels = item.getInt(Tag.NumberOfWaveformChannels, 0);
        long samples = item.getInt(Tag.NumberOfWaveformSamples, 0) & 0xFFFFFFFFL;

        // Preserve the original DS representation instead of caching a parsed numeric value in the item.
        double frequency = parseDS(item.getString(Tag.SamplingFrequency));
        int bitsAllocated = item.getInt(Tag.WaveformBitsAllocated, 0);
        WaveformSampleInterpretation interpretation = WaveformSampleInterpretation
                .fromDicom(item.getString(Tag.WaveformSampleInterpretation));
        int bitsStored = maxBitsStored(item.getSequence(Tag.ChannelDefinitionSequence));
        if (bitsStored <= 0)
            bitsStored = Math.min(bitsAllocated, T261_MAX_BITS_STORED);
        return new WaveformDescriptor(channels, samples, frequency, bitsAllocated, bitsStored, interpretation,
                item.getString(Tag.MultiplexGroupLabel));
    }

    /**
     * Parses the sampling frequency, falling back to zero for absent or malformed decimal strings.
     *
     * @param s decimal-string sampling frequency read from the dataset
     * @return parsed frequency, or zero when unavailable
     */
    private static double parseDS(String s) {
        try {
            return s == null || s.trim().isEmpty() ? 0.0 : Builder.parseDS(s.trim());
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }

    /**
     * Finds the greatest declared significant sample width across channel definitions.
     *
     * @param channelDefinitions channel metadata used to determine the greatest stored sample width
     * @return maximum stored sample width, or zero when unspecified
     */
    private static int maxBitsStored(Sequence channelDefinitions) {
        int max = 0;
        if (channelDefinitions != null)
            for (Attributes channel : channelDefinitions)
                max = Math.max(max, channel.getInt(Tag.WaveformBitsStored, 0));
        return max;
    }

    /**
     * Returns the multiplex group's number of interleaved sample channels.
     *
     * @return number of channels per sample row
     */
    public int getChannels() {
        return channels;
    }

    /**
     * Returns the number of sample rows declared for each channel.
     *
     * @return declared sample rows per channel
     */
    public long getNumberOfSamples() {
        return numberOfSamples;
    }

    /**
     * Returns the declared sampling frequency in hertz.
     *
     * @return samples per second
     */
    public double getSamplingFrequency() {
        return samplingFrequency;
    }

    /**
     * Returns the allocated width of a native sample container.
     *
     * @return allocated sample width in bits
     */
    public int getBitsAllocated() {
        return bitsAllocated;
    }

    /**
     * Returns the greatest significant sample width of the multiplex group.
     *
     * @return significant sample width in bits
     */
    public int getBitsStored() {
        return bitsStored;
    }

    /**
     * Returns the native waveform sample width and signedness.
     *
     * @return DICOM waveform sample interpretation
     */
    public WaveformSampleInterpretation getInterpretation() {
        return interpretation;
    }

    /**
     * Returns the optional multiplex group display label.
     *
     * @return multiplex group label, or null when absent
     */
    public String getLabel() {
        return label;
    }

    /**
     * Computes the unpadded byte length of the multiplex group's native sample data.
     *
     * @return native sample byte length
     */
    public long getNativeLength() {
        return Math.multiplyExact(Math.multiplyExact(numberOfSamples, channels), interpretation.bytesPerSample());
    }

}
