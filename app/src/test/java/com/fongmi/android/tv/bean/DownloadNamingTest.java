package com.fongmi.android.tv.bean;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * 离线下载剧名/集名智能拆分与展示文案测试
 */
public class DownloadNamingTest {

    private Download of(String vodName) {
        Download d = new Download();
        d.setVodName(vodName);
        return d;
    }

    @Test
    public void handlesLongNetdiskFilename() {
        Download d = of("美顺与长生 [5.23GB]WeiShun.Yu.ChangSheng.S01E02.2160p.IQ.WEB-DL.H.265.DDP5.1");
        assertEquals("美顺与长生", d.getSeriesName());
        assertEquals("S01E02 · 2160p", d.getDisplayEpisodeLabel());
    }

    @Test
    public void handlesEpisodeWithSpacesAndResolution() {
        Download d = of("美顺与长生 S01E06 2160p [5.21GB]-1");
        assertEquals("美顺与长生", d.getSeriesName());
        assertEquals("S01E06 2160p [5.21GB]-1", d.getEpisodeLabel());
        assertEquals("S01E06 · 2160p", d.getDisplayEpisodeLabel());
    }

    @Test
    public void preservesShortChineseEpisode() {
        Download d = of("美顺与长生 第02集");
        assertEquals("美顺与长生", d.getSeriesName());
        assertEquals("第02集", d.getDisplayEpisodeLabel());
    }

    @Test
    public void handlesEnglishSeriesWithSpaces() {
        Download d = of("The Last of Us 第01集");
        assertEquals("The Last of Us", d.getSeriesName());
        assertEquals("第01集", d.getDisplayEpisodeLabel());
    }

    @Test
    public void handlesMovieWithoutEpisode() {
        Download d = of("流浪地球2 HD国语");
        assertEquals("流浪地球2", d.getSeriesName());
        assertEquals("HD国语", d.getDisplayEpisodeLabel());
    }
}
