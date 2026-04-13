package com.konovalov.vad.example

import android.Manifest
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import android.content.Intent
import androidx.core.content.FileProvider
import com.google.android.material.button.MaterialButton
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.switchmaterial.SwitchMaterial
import com.konovalov.vad.example.recorder.VoiceRecorder
import com.konovalov.vad.example.recorder.VoiceRecorder.AudioCallback
import com.konovalov.vad.example.recorder.WavWriter
import com.konovalov.vad.yamnet.Vad
import com.konovalov.vad.yamnet.VadYamnet
import com.konovalov.vad.yamnet.config.FrameSize
import com.konovalov.vad.yamnet.config.Mode
import com.konovalov.vad.yamnet.config.SampleRate
import permissions.dispatcher.NeedsPermission
import permissions.dispatcher.RuntimePermissions
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@RuntimePermissions
class VadYamnetFragment : Fragment(),
    AudioCallback,
    View.OnClickListener,
    AdapterView.OnItemSelectedListener {

    private val DEFAULT_SAMPLE_RATE = SampleRate.SAMPLE_RATE_16K
    private val DEFAULT_FRAME_SIZE = FrameSize.FRAME_SIZE_243
    private val DEFAULT_MODE = Mode.NORMAL
    private val DEFAULT_SILENCE_DURATION_MS = 30
    private val DEFAULT_SPEECH_DURATION_MS = 30

    private val SPINNER_SAMPLE_RATE_TAG = "sample_rate"
    private val SPINNER_FRAME_SIZE_TAG = "frame_size"
    private val SPINNER_MODE_TAG = "mode"

    private lateinit var titleTextView: TextView

    private lateinit var recordingButton: FloatingActionButton
    private lateinit var speechTextView: TextView
    private lateinit var openButton: MaterialButton
    private lateinit var playPauseButton: MaterialButton
    private lateinit var deleteButton: MaterialButton

    private lateinit var sampleRateSpinner: Spinner
    private lateinit var frameSpinner: Spinner
    private lateinit var modeSpinner: Spinner
    private lateinit var speechOnlySwitch: SwitchMaterial

    private lateinit var sampleRateAdapter: ArrayAdapter<String>
    private lateinit var frameAdapter: ArrayAdapter<String>
    private lateinit var modeAdapter: ArrayAdapter<String>

    private lateinit var recorder: VoiceRecorder
    private lateinit var vad: VadYamnet
    private var isRecording = false
    private var lastRecordedFile: File? = null
    private var currentWavWriter: WavWriter? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        parent: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_vad_main, parent, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        vad = Vad.builder()
            .setContext(requireContext())
            .setSampleRate(DEFAULT_SAMPLE_RATE)
            .setFrameSize(DEFAULT_FRAME_SIZE)
            .setMode(DEFAULT_MODE)
            .setSilenceDurationMs(DEFAULT_SILENCE_DURATION_MS)
            .setSpeechDurationMs(DEFAULT_SPEECH_DURATION_MS)
            .build()

        recorder = VoiceRecorder(this)

        titleTextView = view.findViewById(R.id.titleTextView)
        titleTextView.setText(R.string.vad_yamnet)

        speechTextView = view.findViewById(R.id.speechTextView)
        sampleRateSpinner = view.findViewById(R.id.sampleRateSpinner)
        sampleRateAdapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, getSampleRates())
        sampleRateSpinner.adapter = sampleRateAdapter
        sampleRateSpinner.tag = SPINNER_SAMPLE_RATE_TAG
        sampleRateSpinner.setSelection(getSampleRates().indexOf(DEFAULT_SAMPLE_RATE.name), false)
        sampleRateSpinner.onItemSelectedListener = this

        frameSpinner = view.findViewById(R.id.frameSampleRateSpinner)
        frameAdapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, getFrameSizes(DEFAULT_SAMPLE_RATE))
        frameSpinner.adapter = frameAdapter
        frameSpinner.tag = SPINNER_FRAME_SIZE_TAG
        frameSpinner.setSelection(getFrameSizes(DEFAULT_SAMPLE_RATE).indexOf(DEFAULT_FRAME_SIZE.name), false)
        frameSpinner.onItemSelectedListener = this

        modeSpinner = view.findViewById(R.id.modeSpinner)
        modeAdapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, modes())
        modeSpinner.adapter = modeAdapter
        modeSpinner.tag = SPINNER_MODE_TAG
        modeSpinner.setSelection(modes().indexOf(DEFAULT_MODE.name), false)
        modeSpinner.onItemSelectedListener = this

        // Initialize file management buttons
        openButton = view.findViewById(R.id.openButton)
        playPauseButton = view.findViewById(R.id.playPauseButton)
        deleteButton = view.findViewById(R.id.deleteButton)

        openButton.setOnClickListener(this)
        playPauseButton.setOnClickListener(this)
        deleteButton.setOnClickListener(this)

        openButton.isEnabled = false
        playPauseButton.isEnabled = false
        deleteButton.isEnabled = false

        // Initialize speech-only switch
        try {
            speechOnlySwitch = view.findViewById(R.id.speechOnlySwitch)
            speechOnlySwitch.isChecked = true
        } catch (e: Exception) {
            // Switch may not exist in layout, continue without it
        }

        recordingButton = view.findViewById(R.id.recordingActionButton)
        recordingButton.setOnClickListener(this)
        recordingButton.isEnabled = false

        activateRecordingButtonWithPermissionCheck()
    }

    override fun onAudio(audioData: ShortArray) {
        val speech = "Speech"
        val soundCategory = vad.classifyAudio(speech, audioData)
        val isSpeech = soundCategory.label == speech

        // Write audio to file if recording
        if (isRecording && currentWavWriter != null) {
            try {
                // Check if we should record this frame based on speechOnlySwitch
                val shouldRecord = try {
                    !speechOnlySwitch.isChecked || isSpeech
                } catch (e: Exception) {
                    true  // If switch doesn't exist, record everything
                }

                if (shouldRecord) {
                    currentWavWriter?.write(audioData)
                }
            } catch (e: Exception) {
                FileLogger.e("VadYamnetFragment", "Error writing audio: ${e.message}")
            }
        }

        // Update UI
        requireActivity().runOnUiThread {
            when (soundCategory.label) {
                speech -> speechTextView.setText(R.string.speech_detected)
                else -> speechTextView.setText(R.string.noise_detected)
            }
        }
    }

    private fun getSampleRates(): List<String> {
        return SampleRate.values().map { it.name }.toList()
    }

    private fun getFrameSizes(sampleRate: SampleRate): List<String> {
        return vad.supportedParameters.get(sampleRate)?.map { it.name }?.toList() ?: emptyList()
    }

    private fun modes(): List<String> {
        return Mode.values().map { it.name }.toList()
    }

    private fun startRecording() {
        isRecording = true

        // Create output file
        val outputDir = FileUtils.getCrazyBunnyDir(requireContext())
        if (!outputDir.exists()) outputDir.mkdirs()

        val dateFormat = SimpleDateFormat("yyyy-MM-dd_HH-mm_EEEE", Locale("ru"))
        val fileName = dateFormat.format(Date()) + ".wav"
        val outputFile = File(outputDir, fileName)

        // Initialize WAV writer with proper parameters
        currentWavWriter = WavWriter(outputFile, vad.sampleRate.value, 1, 16)
        try {
            currentWavWriter?.open()
            lastRecordedFile = outputFile
            FileLogger.i("VadYamnetFragment", "Recording started: ${outputFile.absolutePath}")
        } catch (e: Exception) {
            FileLogger.e("VadYamnetFragment", "Error opening WAV writer: ${e.message}")
            isRecording = false
            return
        }

        recorder.start(vad.sampleRate.value, vad.frameSize.value)
        recordingButton.setImageResource(R.drawable.stop)
    }

    private fun stopRecording() {
        isRecording = false
        recorder.stop()

        // Close WAV writer
        try {
            currentWavWriter?.close()
            if (lastRecordedFile?.exists() == true) {
                FileLogger.i("VadYamnetFragment", "Recording saved: ${lastRecordedFile?.absolutePath} (${lastRecordedFile?.length()} bytes)")
                Toast.makeText(requireContext(), "Recording saved: ${lastRecordedFile?.name}", Toast.LENGTH_SHORT).show()

                // Enable file management buttons
                openButton.isEnabled = true
                playPauseButton.isEnabled = true
                deleteButton.isEnabled = true
            }
        } catch (e: Exception) {
            FileLogger.e("VadYamnetFragment", "Error closing WAV writer: ${e.message}")
        }

        recordingButton.setImageResource(R.drawable.red_dot)
    }

    override fun onClick(v: View) {
        when (v.id) {
            R.id.recordingActionButton -> {
                if (!isRecording) {
                    startRecording()
                } else {
                    stopRecording()
                }
            }
            R.id.openButton -> openRecording()
            R.id.playPauseButton -> playRecording()
            R.id.deleteButton -> deleteRecording()
        }
    }

    private fun openRecording() {
        val file = lastRecordedFile ?: return
        if (!file.exists()) return

        try {
            val uri = FileProvider.getUriForFile(
                requireContext(),
                "${requireContext().packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "audio/wav")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Open recording"))
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Error opening file: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun playRecording() {
        val file = lastRecordedFile ?: return
        if (!file.exists()) {
            Toast.makeText(requireContext(), "File not found", Toast.LENGTH_SHORT).show()
            return
        }

        try {
            val uri = FileProvider.getUriForFile(
                requireContext(),
                "${requireContext().packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "audio/wav")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Error playing file: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun deleteRecording() {
        val file = lastRecordedFile ?: return
        if (!file.exists()) return

        try {
            file.delete()
            lastRecordedFile = null
            openButton.isEnabled = false
            playPauseButton.isEnabled = false
            deleteButton.isEnabled = false
            Toast.makeText(requireContext(), "Recording deleted", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Error deleting file: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onItemSelected(adapterView: AdapterView<*>, view: View, position: Int, l: Long) {
        stopRecording()

        when (adapterView.tag.toString()) {
            SPINNER_SAMPLE_RATE_TAG -> {
                vad.sampleRate = SampleRate.valueOf(sampleRateAdapter.getItem(position).toString())

                frameAdapter.clear()
                frameAdapter.addAll(getFrameSizes(vad.sampleRate))
                frameAdapter.notifyDataSetChanged()
                frameSpinner.setSelection(0)

                vad.frameSize = FrameSize.valueOf(frameAdapter.getItem(0).toString())
            }

            SPINNER_FRAME_SIZE_TAG -> {
                vad.frameSize = FrameSize.valueOf(frameAdapter.getItem(position).toString())
            }

            SPINNER_MODE_TAG -> {
                vad.mode = Mode.valueOf(modeAdapter.getItem(position).toString())
            }
        }
    }

    @NeedsPermission(Manifest.permission.RECORD_AUDIO)
    fun activateRecordingButton() {
        recordingButton.isEnabled = true
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        onRequestPermissionsResult(requestCode, grantResults)
    }

    override fun onNothingSelected(p0: AdapterView<*>?) {}

    override fun onDestroyView() {
        super.onDestroyView()
        if (isRecording) {
            recorder.stop()
            try {
                currentWavWriter?.close()
            } catch (e: Exception) {
                FileLogger.e("VadYamnetFragment", "Error closing writer on destroy: ${e.message}")
            }
        }
        vad.close()
    }
}