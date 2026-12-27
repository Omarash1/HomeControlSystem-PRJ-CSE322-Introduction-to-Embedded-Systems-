/* Minimal replacement for TivaWare's inc/hw_types.h.
 * startup_ewarm.c only needs HWREG. If you install TivaWare, its own
 * inc/ folder can be used instead of this one. */
#ifndef __HW_TYPES_H__
#define __HW_TYPES_H__

#define HWREG(x)    (*((volatile uint32_t *)(x)))

#endif
