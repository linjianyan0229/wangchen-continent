package com.wangchen.tribulation;

/** Parameters for the first, probability checked stage of a tribulation. */
public record TribulationStartRequest(Integer pillCount, Long wardPillItemId, String pillCode) { }
