package com.konovalov.vad.example.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Spinner
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.switchmaterial.SwitchMaterial
import com.konovalov.vad.example.R
import com.konovalov.vad.webrtc.Vad
import com.konovalov.vad.webrtc.VadWebRTC
import com.konovalov.vad.webrtc.config.FrameSize
import com.konovalov.vad.webrtc.config.Mode
import com.konovalov.vad.webrtc.config.SampleRate

class SettingsBottomSheet : BottomSheetDialogFragment() {

    interface Listener {
        fun onApply(sampleRate: SampleRate, frameSize: FrameSize, mode: Mode, speechOnly: Boolean)
    }

    var listener: Listener? = null

    private lateinit var sampleRateSpinner: Spinner
    private lateinit var frameSpinner: Spinner
    private lateinit var modeSpinner: Spinner
    private lateinit var speechOnlySwitch: SwitchMaterial
    private lateinit var applyButton: MaterialButton

    private lateinit var sampleRateAdapter: ArrayAdapter<String>
    private lateinit var frameAdapter: ArrayAdapter<String>
    private lateinit var modeAdapter: ArrayAdapter<String>

    private lateinit var vad: VadWebRTC

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val sr = SampleRate.valueOf(requireArguments().getString(ARG_SAMPLE_RATE)!!)
        val fs = FrameSize.valueOf(requireArguments().getString(ARG_FRAME_SIZE)!!)
        val md = Mode.valueOf(requireArguments().getString(ARG_MODE)!!)
        vad = Vad.builder()
            .setSampleRate(sr)
            .setFrameSize(fs)
            .setMode(md)
            .build()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        return inflater.inflate(R.layout.bottom_sheet_settings, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        sampleRateSpinner = view.findViewById(R.id.sampleRateSpinner)
        frameSpinner = view.findViewById(R.id.frameSampleRateSpinner)
        modeSpinner = view.findViewById(R.id.modeSpinner)
        speechOnlySwitch = view.findViewById(R.id.speechOnlySwitch)
        applyButton = view.findViewById(R.id.applyButton)

        sampleRateAdapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, SampleRate.values().map { it.name })
        sampleRateSpinner.adapter = sampleRateAdapter
        sampleRateSpinner.setSelection(SampleRate.values().indexOf(vad.sampleRate))

        refreshFrameSizes(vad.sampleRate)
        frameSpinner.setSelection(frameAdapter.getPosition(vad.frameSize.name))

        modeAdapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, Mode.values().map { it.name })
        modeSpinner.adapter = modeAdapter
        modeSpinner.setSelection(Mode.values().indexOf(vad.mode))

        speechOnlySwitch.isChecked = requireArguments().getBoolean(ARG_SPEECH_ONLY, true)

        sampleRateSpinner.setOnItemSelectedListener(object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>, view: View?, position: Int, id: Long) {
                val sr = SampleRate.valueOf(sampleRateAdapter.getItem(position)!!)
                vad.sampleRate = sr
                refreshFrameSizes(sr)
                frameSpinner.setSelection(0)
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>) {}
        })

        applyButton.setOnClickListener {
            val sr = SampleRate.valueOf(sampleRateSpinner.selectedItem.toString())
            val fs = FrameSize.valueOf(frameSpinner.selectedItem.toString())
            val md = Mode.valueOf(modeSpinner.selectedItem.toString())
            listener?.onApply(sr, fs, md, speechOnlySwitch.isChecked)
            dismiss()
        }
    }

    private fun refreshFrameSizes(sampleRate: SampleRate) {
        val sizes = vad.supportedParameters[sampleRate]?.map { it.name } ?: emptyList()
        frameAdapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, sizes)
        frameSpinner.adapter = frameAdapter
    }

    companion object {
        private const val ARG_SAMPLE_RATE = "arg_sr"
        private const val ARG_FRAME_SIZE = "arg_fs"
        private const val ARG_MODE = "arg_md"
        private const val ARG_SPEECH_ONLY = "arg_speech_only"

        fun newInstance(sampleRate: SampleRate, frameSize: FrameSize, mode: Mode, speechOnly: Boolean): SettingsBottomSheet {
            val f = SettingsBottomSheet()
            f.arguments = Bundle().apply {
                putString(ARG_SAMPLE_RATE, sampleRate.name)
                putString(ARG_FRAME_SIZE, frameSize.name)
                putString(ARG_MODE, mode.name)
                putBoolean(ARG_SPEECH_ONLY, speechOnly)
            }
            return f
        }
    }
}

