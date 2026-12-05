package com.dnu.sfm.model;

/**
 * Direction of a metal movement recorded by a {@link MetalTransaction}.
 */
public enum MetalTransactionType {
    /** Metal added to the precious metal account (purchase, deposit into storage). */
    ADD,
    /** Metal removed from the precious metal account (sale, withdrawal from storage). */
    WITHDRAW
}
