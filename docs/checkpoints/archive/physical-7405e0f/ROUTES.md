> **Historical evidence only.** Read the [current checkpoint](../../../CHECKPOINT.md) before acting. Older cleanup and resume steps are obsolete.
>
> Source: build/iris-qa/physical-7405e0f/ROUTES.md.  
> Original SHA-256: `a7f5e320dcc129f7b38f69a2ff95d53085c1831de8ba73b9b5fd3b2d3edbbfbf`

# Camera routes on the Pixel 7 Pro

The launch log (`physical-7405e0f/evidence/A02.log`) lists all discovered keys, manual ranges, video sizes, frame rates and optical labels. Each row below combines a fresh opening, stream configuration, UI dump and live capture result. Facing is inferred from the optical Front and main controls and their opened logical devices. Numeric keys are device observations only.

|Key|Optical label|Facing|Opened / bound / active|Focal mm / zoom|Active array|DNG and JPEG|ISO range|Manual focus / WB|Video pipeline and listed rates|Proof|
|---|---|---|---|---|---|---|---|---|---|---|
|2|1×|Rear|0 / 2 / 2|6.81 / 1.0|4080×3072|4080×3072|47..11906|true / true|CLEAN_GPU 60, 30, 15<br>RAW_ISP 60, 30, 15|Live (`physical-7405e0f/evidence/L01-246.log`) · UI (`physical-7405e0f/evidence/L01-246.xml`)|
|3|0.6×|Rear|0 / 3 / 3|1.95 / 1.0|4032×3016|4032×3016|48..10133|true / true|CLEAN_GPU 60, 30, 15<br>RAW_ISP 60, 30, 15|Live (`physical-7405e0f/evidence/L01-228.log`) · UI (`physical-7405e0f/evidence/L01-228.xml`)|
|4|4.8×|Rear|0 / 4 / 4|19.0 / 1.0|4032×3024|4032×3024|18..1142|true / true|CLEAN_GPU 60, 30, 15<br>RAW_ISP 30, 15|Live (`physical-7405e0f/evidence/L01-231.log`) · UI (`physical-7405e0f/evidence/L01-231.xml`)|
|5|ALL only|Rear|0 / 5 / 5|6.81 / 1.0|4080×3072|4080×3072|47..11906|true / true|CLEAN_GPU 30, 15, 60<br>RAW_ISP 30, 15|Live (`physical-7405e0f/evidence/L01-234.log`) · UI (`physical-7405e0f/evidence/L01-234.xml`)|
|6|ALL only|Rear|0 / 6 / 6|19.0 / 1.0|4032×3024|4032×3024|18..1142|true / true|CLEAN_GPU 30, 15, 60<br>RAW_ISP 30, 15|Live (`physical-7405e0f/evidence/L01-237.log`) · UI (`physical-7405e0f/evidence/L01-237.xml`)|
|7|ALL only|Front|1 / 7 / 7|2.74 / 1.0|3840×2736|3840×2736|41..3918|false / true|CLEAN_GPU 30, 15, 24<br>RAW_ISP 30, 15, 24|Live (`physical-7405e0f/evidence/L01-240.log`) · UI (`physical-7405e0f/evidence/L01-240.xml`)|
|8|Front|Front|1 / 8 / 8|2.74 / 1.0|3440×2448|3440×2448|41..3918|false / true|CLEAN_GPU 30, 15, 24<br>RAW_ISP 30, 15, 24|Live (`physical-7405e0f/evidence/L01-243.log`) · UI (`physical-7405e0f/evidence/L01-243.xml`)|

All seven choices used logical cameras with bound physical outputs. Optical mode groups the repeated focal lengths. No separately exposed standalone route or zoom breakpoint was exercised. All seven photo sessions advertised RAW DNG, clean JPEG and RAW burst. Listed video rates apply to the pipeline overall. Individual size, rate and color profile combinations still need validation.
