// SPDX-License-Identifier: Apache-2.0
// Replay the original unboxed progress load. Only D0 is dead at either site.
// Quantize to eighths without branches on FP flags or changing integer NZCV.
.section .rodata.transition_blur,"a",%progbits
.balign 8
.global kh_blur_start, kh_blur_back, kh_blur_flag, kh_blur_end
kh_blur_start:
    nop
    str x16, [x15, #-16]!
    ldr x16, 1f
    ldar w16, [x16]
    cbz w16, 2f
    fcvtzs x16, d0, #3
    scvtf d0, x16, #3
2:  ldr x16, [x15], #16
kh_blur_back:
    nop
.balign 8
kh_blur_flag:
1:  .quad 0
// Folder only. X0 is the animation context, X1 the controller, X2 the
// style selector. Saved compressed identities are never dereferenced. Bound
// reuse from the last actual call, even if progress stalls indefinitely.
.global kh_folder_start, kh_folder_back, kh_folder_skip, kh_folder_flag, kh_folder_state
kh_folder_start:
    nop
    stp x16, x17, [x15, #-48]!
    stp x13, x14, [x15, #16]
    mrs x17, nzcv
    str x17, [x15, #32]
    ldr x17, .Lstate
    ldr x16, .Lflag
    ldar w16, [x16]
    cbz w16, .Lreset
    fcvtzs x16, d0, #3
    scvtf d0, x16, #3
    sub x13, x16, #1
    cmp x13, #6
    b.hi .Lreset
    // Same compressed parameter read as _setFolderClingBlur. Do not
    // suppress the launcher's missing-parameter check.
    ldur w13, [x1, #0x23]
    cmp w13, w22
    b.eq .Lreset
    // Keep all four 32-bit identities separate. X26 identifies the isolate.
    bfi x13, x16, #32, #3
    ldr x14, [x17]
    cmp x14, x13
    b.ne .Lpublish
    ldr x14, [x17, #8]
    cmp x14, x26
    b.ne .Lpublish
    mov w16, w0
    bfi x16, x1, #32, #32
    ldr x14, [x17, #16]
    cmp x14, x16
    b.ne .Lpublish
    ldr w14, [x17, #24]
    cmp w14, w2
    b.ne .Lpublish
    ldr x16, [x17, #32]
    mrs x14, cntvct_el0
    sub x16, x14, x16
    mrs x14, cntfrq_el0
    cmp x16, x14, lsr #5
    b.hs .Lpublish
    ldr x17, [x15, #32]
    msr nzcv, x17
    ldp x13, x14, [x15, #16]
    ldp x16, x17, [x15], #48
kh_folder_skip:
    nop
.Lpublish:
    mrs x14, cntvct_el0
    mov w16, w0
    bfi x16, x1, #32, #32
    stp x13, x26, [x17]
    str x16, [x17, #16]
    str w2, [x17, #24]
    str x14, [x17, #32]
    b .Lcall
.Lreset:
    str xzr, [x17]
.Lcall:
    ldr x17, [x15, #32]
    msr nzcv, x17
    ldp x13, x14, [x15, #16]
    ldp x16, x17, [x15], #48
kh_folder_back:
    nop
.balign 8
kh_folder_flag:
.Lflag: .quad 0
kh_folder_state:
.Lstate: .quad 0
kh_blur_end:
.section .note.GNU-stack,"",%progbits

// Only the initial resume boolean. The callback keeps its timer, visibility
// detector and later resume/pause logic. X2 holds the widget before the ADD.
.section .rodata.drawer_idle,"a",%progbits
.balign 8
.global kh_idle_start, kh_idle_back, kh_idle_flag, kh_idle_end
kh_idle_start:
    nop
    stp x16, x17, [x15, #-32]!
    mrs x17, nzcv
    str x17, [x15, #16]
    ldr x16, 1f
    ldar w16, [x16]
    cbz w16, 2f
    ldur w16, [x1, #0xb]
    add x16, x16, x28, lsl #32
    // MamlIconWidget.tag. The optional global-key override at 0x63 is
    // usually null and is not the tag used by the visibility callback.
    ldur w16, [x16, #0x23]
    tbz w16, #0, 2f
    cmp w16, w22
    b.eq 2f
    add x16, x16, x28, lsl #32
    ldur x17, [x16, #-1]
    ubfx x17, x17, #12, #20
    cmp x17, #94
    b.ne 2f
    ldur w17, [x16, #7]
    // One-byte string length is a tagged Smi. Match drawer_<index>_mamlIcon_
    // or recommend_mamlIcon_ exactly, and require a nonempty app identifier.
    cmp w17, #38
    b.lo 2f
    cmp w17, #2048
    b.hi 2f
    str x16, [x15, #24]
    ldur x17, [x16, #15]
    ldr x16, 3f
    eor x16, x16, x17
    lsl x16, x16, #8
    cbnz x16, 5f
    ldr x16, [x15, #24]
    ldur w17, [x16, #7]
    lsr w17, w17, #1
    sub w17, w17, #18
    cmp w17, #10
    mov w2, #10
    csel w17, w17, w2, ls
    add x2, x22, #0x20
    add x16, x16, #22
    str w17, [x15, #24]
7:  ldrb w17, [x16], #1
    sub w17, w17, #'0'
    cmp w17, #9
    b.hi 2f
    ldr w17, [x15, #24]
    sub w17, w17, #1
    str w17, [x15, #24]
    ldrb w17, [x16]
    cmp w17, #'_'
    b.eq 6f
    ldr w17, [x15, #24]
    cbnz w17, 7b
    b 2f
5:  ldr x16, 8f
    cmp x17, x16
    b.ne 2f
    ldr x16, [x15, #24]
    ldur w17, [x16, #7]
    cmp w17, #40
    b.lo 2f
    ldrb w17, [x16, #23]
    cmp w17, #'d'
    b.ne 2f
    add x16, x16, #24
6:  ldurh w17, [x16, #8]
    mov x2, #0x5f6e
    cmp w17, w2
    add x2, x22, #0x20
    b.ne 2f
    ldr x16, [x16]
    ldr x17, 9f
    cmp x16, x17
    b.ne 2f
4:  add x2, x22, #0x30
2:  ldr x17, [x15, #16]
    msr nzcv, x17
    ldp x16, x17, [x15], #32
kh_idle_back:
    nop
.balign 8
3:  .ascii "drawer_\0"
8:  .ascii "recommen"
9:  .ascii "_mamlIco"
kh_idle_flag:
1:  .quad 0
kh_idle_end:
