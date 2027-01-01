import unittest

from preview_report import rows, report, recordings, presentation_gaps, presentation_delay, qa_preview_layer


class PreviewReportTest(unittest.TestCase):
    def test_exact_qa_surface_name_only(self):
        layer = 'a7155eb SurfaceView[dev.iris.one.qa/dev.iris.one.MainActivity](BLAST)#234'
        listing = 'RequestedLayerState{' + layer + ' parentId=99 z=1}'
        self.assertEqual(layer, qa_preview_layer(listing))
        self.assertEqual(layer, qa_preview_layer(layer + '\n' + layer.replace('.qa/', '/')))
        with self.assertRaises(ValueError):
            qa_preview_layer(listing + '\n' + layer.replace('234', '235'))

    def test_delay_requires_unique_buffer_and_valid_presentation(self):
        line = 'I CAM_VERIFY: RecordingSwap sourceNs=10 beforeNs=100 afterNs=200'
        sample = '150 90000010 151'
        self.assertEqual([90.0], list(presentation_delay([sample, sample], [line])))
        for other in ('160 90000010 161', '150 90000011 151'):
            self.assertEqual([], list(presentation_delay([sample, other], [line])))
        self.assertEqual([], list(presentation_delay(['150 9223372036854775807 151', '201 300 202'], [line])))

    def test_presentation_excludes_idle_pending_and_disconnected_samples(self):
        samples = ['0 10000000 1\n0 40000000 1',
                   '0 40000000 1\n0 90000000 1\n0 9223372036854775807 1',
                   '0 90000000 1\n0 123000000 1', '0 999000000 1']
        self.assertEqual([50.0, 33.0], list(presentation_gaps(samples)))

    first = '01-01 00:00:00.100  123  456 I CAM_VERIFY: GPU first frame GpuTelemetry(output=Dimensions(width=1920, height=1080))'
    window = ('01-01 00:00:03.100  123  456 I CAM_VERIFY: Preview RAW_ISP LOG swapFps=29.75 '
              'rejected=1 frames=90 meanFrameMs=20 meanUploadMs=12.25 meanDisplayMs=6.5 displays=90')

    def test_stream_dimensions_do_not_leak_across_threads(self):
        samples = list(rows([self.first, self.window.replace('456 I', '789 I'), self.window]))
        self.assertEqual([s[4] for s in samples], ['unknown', '1920x1080'])
        self.assertEqual(samples[1][2:4], ('RAW_ISP', 'LOG'))
        self.assertIn('29.75', list(report([self.window]))[1])

    def test_distinguishes_recording_from_idle(self):
        rec = self.window.replace('Preview ', 'RecordingPreview ') + ' meanEncodeMs=15.4'
        table = list(report([self.first, self.window, rec]))
        self.assertTrue(table[1].startswith('idle'))
        self.assertTrue(table[2].startswith('REC'))
        self.assertIn('15.4', table[2])

    def test_matches_inspection_by_process_filename_and_profile(self):
        start = '123 999 I CAM_VERIFY: Recording file=test.mp4 rotation=90'
        rec = self.window.replace('Preview ', 'RecordingPreview ') + ' maxSwapGapMs=73.1'
        end = ('123 999 I CAM_VERIFY: Inspection file=test.mp4 pipeline=RAW_ISP requested=LOG '
               'width=3840 height=2160 fps=29.99 maxVideoDeltaUs=33341 dropped=0 ptsMonotonic=true')
        for wrong in (end.replace('123', '987'), end.replace('test.mp4', 'other.mp4'), end.replace('LOG', 'REC_709')):
            self.assertEqual([], list(recordings([start, rec, wrong])))
        result, = recordings([start, rec, end])
        self.assertIn('max gap 73.10 ms', result)
        self.assertIn('max gap 33.34 ms', result)
        rec += ' intervals=99 startGapMs=74 p95Ms=38 p99Ms=42 lateSwaps=2 lateSources=1'
        self.assertIn('late swaps/sources 2/1 over 99 intervals', next(recordings([start, rec, end])))
        self.assertIn('startup gap unavailable', next(recordings([start, rec.replace('=74', '=0'), end])))

    def test_legacy_windows_have_no_gap_measurements(self):
        self.assertIn('n/a / n/a / n/a', list(report([self.window]))[1])
        event = self.window + ' maxSourceGapMs=33 maxSwapGapMs=51 maxAddedDelayMs=18'
        self.assertIn('33.00 / 51.00 / 18.00', list(report([event]))[1])

    def test_ignores_recording_and_rejects_truncated_windows(self):
        self.assertFalse(list(rows([self.first, '123 456 I CAM_VERIFY: GL submission RAW_ISP frames=90'])))
        with self.assertRaises(ValueError):
            list(rows([self.window.split(' frames=')[0]]))


if __name__ == '__main__':
    unittest.main()
