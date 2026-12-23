package com.aque.pluggy;

import com.aque.asset.Asset;
import com.aque.asset.dto.response.IgnoredPosition;

import java.util.List;

public record PluggyMappingResult(List<Asset> assets, List<IgnoredPosition> ignored) {
}
