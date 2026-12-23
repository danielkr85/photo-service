package com.narvalo.photoservice.processing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class VideoToolsTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @TempDir Path dir;

    @Test
    void probeResult_warningsOnStandardErrorAreNotesNotFailures() throws Exception {
        // ffprobe exits 0 and still prints this for some camera MOVs; it once broke the JSON and failed every one.
        String json = """
                {"streams":[{"codec_type":"video","codec_name":"h264","width":3840,"height":2160}],
                 "format":{"format_name":"mov,mp4,m4a,3gp,3g2,mj2","duration":"15.015000"}}
                """;
        java.util.List<String> notes = new java.util.ArrayList<>();
        VideoInfo info = VideoTools.probeResult(new ExternalCommand.Result(java.util.List.of("ffprobe", "x.mov"), 0,
                json, "[mov,mp4,m4a,3gp,3g2,mj2 @ 0x59] Referenced QT chapter track not found\n"), notes::add);
        assertThat(info.width()).isEqualTo(3840);
        assertThat(info.durationMs()).isEqualTo(15015);
        assertThat(notes).containsExactly("ffprobe: [mov,mp4,m4a,3gp,3g2,mj2 @ 0x59] Referenced QT chapter track not found");
    }

    @Test
    void probeResult_failureKeepsTheToolsOutputForAdmins() {
        assertThatThrownBy(() -> VideoTools.probeResult(new ExternalCommand.Result(java.util.List.of("ffprobe", "x.mov"),
                1, "", "x.mov: Invalid data found when processing input"), note -> { }))
                .isInstanceOfSatisfying(UnsupportedMediaException.class, e -> {
                    assertThat(e.getMessage()).isEqualTo("This video can't be read: x.mov: Invalid data found when processing input");
                    assertThat(e.detail()).contains("$ ffprobe x.mov", "exit code 1", "Invalid data found");
                });
        assertThatThrownBy(() -> VideoTools.probeResult(new ExternalCommand.Result(java.util.List.of("ffprobe"), 0,
                "not json", ""), note -> { }))
                .isInstanceOfSatisfying(UnsupportedMediaException.class,
                        e -> assertThat(e.detail()).contains("isn't valid JSON"));
    }

    @Test
    void parse_readsIphoneMetadataAndAppliesRotation() throws Exception {
        VideoInfo info = VideoTools.parse(JSON.readTree("""
                {"streams":[
                  {"codec_type":"video","codec_name":"hevc","pix_fmt":"yuv420p10le","width":1920,"height":1080,
                   "side_data_list":[{"side_data_type":"Display Matrix","rotation":-90}]},
                  {"codec_type":"audio","codec_name":"aac"}],
                 "format":{"format_name":"mov,mp4,m4a,3gp,3g2,mj2","duration":"12.345000","tags":{
                   "creation_time":"2023-07-04T18:00:05.000000Z",
                   "com.apple.quicktime.creationdate":"2023-07-04T20:00:01+0200",
                   "com.apple.quicktime.location.ISO6709":"+48.8584+002.2945+035.000/",
                   "com.apple.quicktime.make":"Apple","com.apple.quicktime.model":"iPhone 15"}}}
                """));
        assertThat(info.width()).isEqualTo(1080);
        assertThat(info.height()).isEqualTo(1920);
        assertThat(info.durationMs()).isEqualTo(12345);
        assertThat(info.takenAt()).isEqualTo(Instant.parse("2023-07-04T18:00:01Z"));
        assertThat(info.latitude()).isEqualTo(48.8584);
        assertThat(info.longitude()).isEqualTo(2.2945);
        assertThat(info.make()).isEqualTo("Apple");
        assertThat(info.model()).isEqualTo("iPhone 15");
        assertThat(info.videoCodec()).isEqualTo("hevc");
        assertThat(info.browserSafe("mov")).isFalse();
    }

    @Test
    void parse_ignoresClocklessDatesCoverArtAndNoVideo() throws Exception {
        VideoInfo info = VideoTools.parse(JSON.readTree("""
                {"streams":[
                  {"codec_type":"video","codec_name":"mjpeg","disposition":{"attached_pic":1},"width":10,"height":10},
                  {"codec_type":"video","codec_name":"h264","pix_fmt":"yuv420p","width":640,"height":480,
                   "tags":{"rotate":"0","creation_time":"1970-01-01T00:00:00.000000Z"}}],
                 "format":{"format_name":"mov,mp4","tags":{"creation_time":"1904-01-01T00:00:00.000000Z"}}}
                """));
        assertThat(info.width()).isEqualTo(640);
        assertThat(info.takenAt()).isNull();
        assertThat(info.audioCodec()).isNull();
        assertThat(info.durationMs()).isNull();
        assertThat(info.browserSafe("mp4")).isTrue();
        assertThat(info.browserSafe("avi")).isFalse();

        assertThatThrownBy(() -> VideoTools.parse(JSON.readTree(
                "{\"streams\":[{\"codec_type\":\"audio\",\"codec_name\":\"mp3\"}],\"format\":{}}")))
                .isInstanceOf(UnsupportedMediaException.class)
                .hasMessage("This file has no video track");
    }

    @Test
    void location_rejectsNullIslandAndGarbage() {
        assertThat(VideoTools.location("+00.0000+000.0000/")).containsExactly(null, null);
        assertThat(VideoTools.location("nowhere")).containsExactly(null, null);
        assertThat(VideoTools.location("-33.8688+151.2093/")).containsExactly(-33.8688, 151.2093);
    }

    @Test
    void realClips_probePosterAndPlaybackCopy() throws Exception {
        assumeTrue(TestVideos.ffmpegAvailable(), "ffmpeg is not installed");
        VideoTools tools = new VideoTools("ffmpeg", "ffprobe");
        Path h264 = TestVideos.make(dir.resolve("clip.mp4"), TestVideos.h264(),
                "creation_time=2022-03-04T05:06:07Z");
        VideoInfo info = tools.probe(h264);
        assertThat(info.videoCodec()).isEqualTo("h264");
        assertThat(info.audioCodec()).isEqualTo("aac");
        assertThat(info.width()).isEqualTo(320);
        assertThat(info.height()).isEqualTo(240);
        assertThat(info.durationMs()).isBetween(1900L, 2200L);
        assertThat(info.takenAt()).isEqualTo(Instant.parse("2022-03-04T05:06:07Z"));
        assertThat(info.browserSafe("mp4")).isTrue();

        BufferedImage poster = ImageIO.read(tools.poster(h264, info, dir).toFile());
        assertThat(poster.getWidth()).isEqualTo(320);

        Path hevc = TestVideos.make(dir.resolve("clip.mov"), TestVideos.hevc());
        VideoInfo hevcInfo = tools.probe(hevc);
        assertThat(hevcInfo.videoCodec()).isEqualTo("hevc");
        assertThat(hevcInfo.browserSafe("mov")).isFalse();
        Path copy = tools.playbackCopy(hevc, hevcInfo, dir);
        VideoInfo copyInfo = tools.probe(copy);
        assertThat(copyInfo.videoCodec()).isEqualTo("h264");
        assertThat(copyInfo.audioCodec()).isEqualTo("aac");
        assertThat(copyInfo.browserSafe("mp4")).isTrue();
    }

    @Test
    void probe_rejectsNonVideo() throws Exception {
        assumeTrue(TestVideos.ffmpegAvailable(), "ffmpeg is not installed");
        Path text = java.nio.file.Files.writeString(dir.resolve("notes.mp4"), "not a video");
        assertThatThrownBy(() -> new VideoTools("ffmpeg", "ffprobe").probe(text))
                .isInstanceOf(UnsupportedMediaException.class);
    }
}
