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
package org.miaixz.bus.image.nimble.opencv.tile;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.opencv.core.Mat;
import org.miaixz.bus.opencv.core.Rect;

/**
 * Experimental traversal scaffold for copying padded image tiles into and out of processing buffers. The per-tile
 * operation is not implemented, so this class does not currently provide a working processing algorithm. This is not a
 * stable API and may change or be removed.
 *
 * @author Kimi Liu
 */
public class TiledAlgorithm {

    /**
     * The m tile size value.
     */
    private final int mTileSize;

    /**
     * The m padding value.
     */
    private final int mPadding;

    /**
     * The m border type value.
     */
    private final int mBorderType;

    /**
     * Creates a new instance.
     *
     * @param tileSize   the tile size.
     * @param padding    the padding.
     * @param borderType the border type.
     */
    public TiledAlgorithm(int tileSize, int padding, int borderType) {
        this.mTileSize = tileSize;
        this.mPadding = padding;
        this.mBorderType = borderType;
    }

    /**
     * Executes the process operation.
     *
     * @param sourceImage the source image.
     * @param resultImage the result image.
     */
    void process(Mat sourceImage, Mat resultImage) {
        if (sourceImage.rows() != resultImage.rows() || sourceImage.cols() != resultImage.cols()) {
            throw new IllegalStateException(Normal.EMPTY);
        }

        final int rows = (sourceImage.rows() / mTileSize) + (sourceImage.rows() % mTileSize != 0 ? 1 : 0);
        final int cols = (sourceImage.cols() / mTileSize) + (sourceImage.cols() % mTileSize != 0 ? 1 : 0);

        Mat tileInput = new Mat();
        Mat tileOutput = new Mat();

        for (int rowTile = 0; rowTile < rows; rowTile++) {
            for (int colTile = 0; colTile < cols; colTile++) {
                Rect srcTile = new Rect(colTile * mTileSize - mPadding, rowTile * mTileSize - mPadding,
                        mTileSize + 2 * mPadding, mTileSize + 2 * mPadding);
                Rect dstTile = new Rect(colTile * mTileSize, rowTile * mTileSize, mTileSize, mTileSize);

                copySourceTile(sourceImage, tileInput, srcTile);
                processTileImpl(tileInput, tileOutput);
                copyTileToResultImage(tileOutput, resultImage, dstTile);
            }
        }
    }

    /**
     * Copies the tile to result image.
     *
     * @param tileOutput  the tile output.
     * @param resultImage the result image.
     * @param dstTile     the dst tile.
     */
    private void copyTileToResultImage(Mat tileOutput, Mat resultImage, Rect dstTile) {
        Rect srcTile = new Rect(mPadding, mPadding, mTileSize, mTileSize);

        int x = dstTile.x;
        int y = dstTile.y;

        if (x >= resultImage.cols()) {
            dstTile.width -= x - resultImage.cols();
            srcTile.width -= x - resultImage.cols();
        }

        if (y >= resultImage.rows()) {
            dstTile.height -= y - resultImage.rows();
            srcTile.height -= y - resultImage.rows();
        }

        Mat tileView = tileOutput.submat(srcTile);
        Mat dstView = resultImage.submat(dstTile);

        assert (tileView.rows() == dstView.rows());
        assert (tileView.cols() == dstView.cols());

        tileView.copyTo(dstView);
    }

    /**
     * Placeholder for per-tile processing. The current implementation leaves both matrices unchanged.
     *
     * @param tileInput  the tile input.
     * @param tileOutput the tile output.
     */
    private void processTileImpl(Mat tileInput, Mat tileOutput) {
        // No tile processing is currently implemented.
    }

    /**
     * Copies the source tile.
     *
     * @param sourceImage the source image.
     * @param tileInput   the tile input.
     * @param tile        the tile.
     */
    private void copySourceTile(Mat sourceImage, Mat tileInput, Rect tile) {
        TiledProcessor.copyTileFromSource(sourceImage, tileInput, tile, mBorderType, tile.x, tile.y);
    }

}
