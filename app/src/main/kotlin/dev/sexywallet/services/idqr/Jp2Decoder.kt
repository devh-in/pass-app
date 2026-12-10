package dev.sexywallet.services.idqr

import jj2000.j2k.codestream.HeaderInfo
import jj2000.j2k.codestream.reader.BitstreamReaderAgent
import jj2000.j2k.codestream.reader.HeaderDecoder
import jj2000.j2k.entropy.decoder.EntropyDecoder
import jj2000.j2k.fileformat.reader.FileFormatReader
import jj2000.j2k.image.BlkImgDataSrc
import jj2000.j2k.image.Coord
import jj2000.j2k.image.DataBlkInt
import jj2000.j2k.image.ImgDataConverter
import jj2000.j2k.image.invcomptransf.InvCompTransf
import jj2000.j2k.quantization.dequantizer.Dequantizer
import jj2000.j2k.roi.ROIDeScaler
import jj2000.j2k.util.FacilityManager
import jj2000.j2k.util.ISRandomAccessIO
import jj2000.j2k.util.MsgLogger
import jj2000.j2k.util.ParameterList
import jj2000.j2k.wavelet.synthesis.InverseWT
import java.io.ByteArrayInputStream

/** A decoded image as ARGB pixels, row by row. */
class ArgbImage(val width: Int, val height: Int, val pixels: IntArray)

/**
 * JPEG 2000 (raw codestream or JP2 file) to pixels, using JJ2000's decoding pipeline directly.
 * JJ2000's own Decoder class pulls in AWT, which Android doesn't have, so it is not used.
 */
object Jp2Decoder {
    fun decode(bytes: ByteArray): ArgbImage {
        quietLogs()
        val params = ParameterList(defaults())
        val input = ISRandomAccessIO(ByteArrayInputStream(bytes), bytes.size, 1, bytes.size)

        val ff = FileFormatReader(input)
        ff.readFileFormat()
        if (ff.JP2FFUsed) input.seek(ff.firstCodeStreamPos)

        val info = HeaderInfo()
        val header = HeaderDecoder(input, params, info)
        val comps = header.numComps
        val specs = header.decoderSpecs
        val depth = IntArray(comps) { header.getOriginalBitDepth(it) }

        val reader = BitstreamReaderAgent.createInstance(input, header, params, specs, false, info)
        val entropy: EntropyDecoder = header.createEntropyDecoder(reader, params)
        val roi: ROIDeScaler = header.createROIDeScaler(entropy, params, specs)
        val dequantizer: Dequantizer = header.createDequantizer(roi, depth, specs)
        val wavelet = InverseWT.createInstance(dequantizer, specs)
        wavelet.setImgResLevel(reader.imgRes)
        val converter = ImgDataConverter(wavelet, 0)
        val image: BlkImgDataSrc = InvCompTransf(converter, specs, depth, params)

        return toArgb(image, depth)
    }

    private fun toArgb(src: BlkImgDataSrc, depth: IntArray): ArgbImage {
        val w = src.imgWidth
        val h = src.imgHeight
        val out = IntArray(w * h) { 0xFF000000.toInt() }
        val channels = minOf(src.numComps, 3)
        val tiles = src.getNumTiles(Coord())

        for (ty in 0 until tiles.y) for (tx in 0 until tiles.x) {
            src.setTile(tx, ty)
            val tile = src.tileIdx
            for (c in 0 until channels) {
                val tw = src.getTileCompWidth(tile, c)
                val th = src.getTileCompHeight(tile, c)
                val x0 = src.getCompULX(c) - src.imgULX
                val y0 = src.getCompULY(c) - src.imgULY
                val blk = DataBlkInt(0, 0, tw, th)
                val data = src.getInternCompData(blk, c) as DataBlkInt
                val values = data.dataInt
                val fixed = src.getFixedPoint(c)
                val bits = src.getNomRangeBits(c)
                val half = 1 shl (bits - 1)
                val max = (1 shl bits) - 1
                val shift = channelShift(c, channels)
                for (y in 0 until th) {
                    val row = data.offset + y * data.scanw
                    for (x in 0 until tw) {
                        var v = (values[row + x] shr fixed) + half
                        v = v.coerceIn(0, max)
                        if (bits != 8) v = v * 255 / max
                        val px = (y0 + y) * w + (x0 + x)
                        if (px !in out.indices) continue
                        out[px] = if (channels == 1) 0xFF000000.toInt() or (v shl 16) or (v shl 8) or v
                        else out[px] or (v shl shift)
                    }
                }
            }
        }
        return ArgbImage(w, h, out)
    }

    private fun channelShift(c: Int, channels: Int) = if (channels == 1) 0 else 16 - 8 * c

    /** The defaults JJ2000's command-line decoder would use, gathered without loading that class. */
    private fun defaults(): ParameterList {
        val pl = ParameterList()
        val decoder = arrayOf(
            "u" to "off", "v" to "off", "verbose" to "off", "rate" to "-1", "nbytes" to "-1",
            "parsing" to "on", "ncb_quit" to "-1", "l_quit" to "-1", "m_quit" to "-1", "poc_quit" to "off",
            "one_tp" to "off", "comp_transf" to "on", "debug" to "off", "cdstr_info" to "off",
            "nocolorspace" to "on", "colorspace_debug" to "off",
        )
        for ((k, v) in decoder) pl[k] = v
        listOf(
            BitstreamReaderAgent.getParameterInfo(), EntropyDecoder.getParameterInfo(), ROIDeScaler.getParameterInfo(),
            Dequantizer.getParameterInfo(), InvCompTransf.getParameterInfo(), HeaderDecoder.getParameterInfo(),
        ).forEach { info -> info?.forEach { row -> if (row.size > 3 && row[3] != null && !pl.containsKey(row[0])) pl[row[0]] = row[3] } }
        return pl
    }

    private var silenced = false

    /** JJ2000 prints progress to stdout by default. */
    private fun quietLogs() {
        if (silenced) return
        FacilityManager.registerMsgLogger(null, object : MsgLogger {
            override fun printmsg(sev: Int, msg: String?) {}
            override fun println(str: String?, flind: Int, ind: Int) {}
            override fun flush() {}
        })
        silenced = true
    }
}
