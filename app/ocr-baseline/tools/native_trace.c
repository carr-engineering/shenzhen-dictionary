/* Evaluation-only ARM64 traces of the cached ML Kit 17.0.0 OCR pipeline.
 * Built freestanding with the existing Kotlin/Native LLVM; never linked into an app.
 * All registers are preserved and the original prologue is checked before patching.
 * The hook is process-local and removable; the library file is never modified.
 */
#define TRACE_LIMIT 16384
typedef unsigned long U;
typedef unsigned int I;
typedef unsigned char B;
extern void *fopen(const char *, const char *);
extern int fclose(void *);
extern int fprintf(void *, const char *, ...);
extern U fwrite(const void *, U, U, void *);
extern int snprintf(char *, U, const char *, ...);
extern char *strstr(const char *, const char *);
extern int memcmp(const void *, const void *, U);
extern void *memcpy(void *, const void *, U);
extern int getpagesize(void);
extern int mprotect(void *, U, int);
extern void *mmap(void *, U, int, int, int, long);
extern int munmap(void *, U);
struct Info { U addr; const char *name; const void *phdr; unsigned short phnum; };
extern int dl_iterate_phdr(int (*)(struct Info *, U, void *), void *);

static char root[1024], tag[160];
static U library_base, target;
static B original[16];
static volatile I sequence;
static B tensor_mode;
static struct { U sp, lr, output, groups, peaks[3], outputs[8]; B active; } returns[TRACE_LIMIT];
__attribute__((visibility("hidden"))) void trace_exit(void);
__attribute__((visibility("hidden"))) void *g_trampoline;

static void flush(void *p, U size) {
    U ctr;
    __asm__ volatile("mrs %0, ctr_el0" : "=r"(ctr));
    U dline = 4UL << ((ctr >> 16) & 15), iline = 4UL << (ctr & 15);
    for (U a = (U)p & ~(dline-1); a < (U)p+size; a += dline)
        __asm__ volatile("dc cvau, %0" :: "r"(a) : "memory");
    __asm__ volatile("dsb ish" ::: "memory");
    for (U a = (U)p & ~(iline-1); a < (U)p+size; a += iline)
        __asm__ volatile("ic ivau, %0" :: "r"(a) : "memory");
    __asm__ volatile("dsb ish\nisb" ::: "memory");
}

static void write_detections(void *f, const U *vector, const U *scales) {
    U n=(vector[1]-vector[0])/0x118;
    fprintf(f,"[");if(n>10000){fprintf(f,"]");return;}
    for(U i=0;i<n;i++) {
        const B *item=(const B *)(vector[0]+i*0x118);
        const B *box=*(const B *const *)(item+0xd0);
        const B *info=*(const B *const *)(item+0xe0);
        fprintf(f,"%s{\"box\":[",i ? ",":"");
        for(U j=0;j<4;j++)fprintf(f,"%s%d",j ? ",":"",box ? ((const int *)(box+0x20))[j]:0);
        fprintf(f,",%.9g],\"score\":%.9g,\"curved\":%d,\"height_var\":%.9g",box ? (double)*(const float *)(box+0x30):0,(double)*(const float *)(item+0xe8),box ? *(const I *)(box+0x10)&1:0,info ? (double)*(const float *)(info+0x20):0);
        if(scales && (scales[1]-scales[0])/4==n)fprintf(f,",\"scale\":%d",((const int *)scales[0])[i]);
        fprintf(f,"}");
    }
    fprintf(f,"]");
}

static void write_int_vector(void *f, const U *v) {
    U n=(v[1]-v[0])/4;fprintf(f,"[");
    if(n<=10000)for(U i=0;i<n;i++)fprintf(f,"%s%d",i ? ",":"",((const int *)v[0])[i]);
    fprintf(f,"]");
}

static void write_groups(void *f, const U *v) {
    U n=(v[1]-v[0])/24;fprintf(f,"[");
    if(n<=10000)for(U i=0;i<n;i++) {
        if(i)fprintf(f,",");write_int_vector(f,(const U *)(v[0]+i*24));
    }
    fprintf(f,"]");
}

static void write_float_vector(void *f, const U *v) {
    U n=(v[1]-v[0])/4;fprintf(f,"[");
    if(n<=10000)for(U i=0;i<n;i++)fprintf(f,"%s%.9g",i ? ",":"",(double)((const float *)v[0])[i]);
    fprintf(f,"]");
}

static void write_float(void *f, float value) {
    if(__builtin_isfinite(value))fprintf(f,"%.9g",(double)value);else fprintf(f,"null");
}

__attribute__((visibility("hidden"), noinline)) void trace_capture(U *regs) {
    if(tensor_mode==14) {
        U n=regs[3];if(n>10000 || regs[1]>10000)return;
        I id=__atomic_fetch_add(&sequence,1,__ATOMIC_RELAXED);if(id>=TRACE_LIMIT)return;
        const U *stack=(const U *)((const B *)regs+0x320);
        returns[id].sp=(U)stack;returns[id].lr=regs[30];returns[id].output=regs[6];
        returns[id].outputs[0]=regs[7];returns[id].outputs[1]=stack[0];
        __atomic_store_n(&returns[id].active,1,__ATOMIC_RELEASE);regs[30]=(U)&trace_exit;
        char path[1200];snprintf(path,sizeof(path),"%s/piecewise-%05u.json",root,id);void *f=fopen(path,"w");if(!f)return;
        U members[2]={regs[2],regs[2]+n*4};
        fprintf(f,"{\"tag\":\"%s\",\"index\":%u,\"max_segments\":%u,\"members\":",tag,id,(I)regs[5]);write_int_vector(f,members);
        fprintf(f,",\"boxes\":[");
        for(U i=0;i<n;i++) {
            int member=((const int *)regs[2])[i];if(member<0 || (U)member>=regs[1])continue;
            const B *b=(const B *)(regs[0]+(U)member*56);
            fprintf(f,"%s[%d,%d,%d,%d,%d,%.9g]",i ? ",":"",member,*(const int *)(b+0x20),*(const int *)(b+0x24),*(const int *)(b+0x28),*(const int *)(b+0x2c),(double)*(const float *)(b+0x30));
        }
        const U *anchors=(const U *)regs[4];fprintf(f,"],\"anchors\":[");U count=0;
        if(anchors[0]<2) {
            if(anchors[1])fprintf(f,"%d",(int)anchors[2]);
        } else if(anchors[0]<=65535) {
            const B *control=(const B *)anchors[2];const int *keys=(const int *)anchors[3];
            for(U i=0;i<anchors[0];i++)if(control[i]<128)fprintf(f,"%s%d",count++ ? ",":"",keys[i]);
        }
        fprintf(f,"]}\n");fclose(f);return;
    }
    if(tensor_mode==13) {
        U caller=regs[30]-library_base;
        if(caller<0x4d8758 || caller>=0x4da300)return; /* Root sort inside the post-fit filter only. */
        const U *vector=*(const U *const *)regs[2];U n=(regs[1]-regs[0])/4;
        if(n>10000 || (vector[1]-vector[0])/0x118!=n)return;
        I id=__atomic_fetch_add(&sequence,1,__ATOMIC_RELAXED);if(id>=TRACE_LIMIT)return;
        returns[id].sp=(U)((const B *)regs+0x320);returns[id].lr=regs[30];
        returns[id].output=regs[0];returns[id].groups=regs[1];
        __atomic_store_n(&returns[id].active,1,__ATOMIC_RELEASE);regs[30]=(U)&trace_exit;
        char path[1200];snprintf(path,sizeof(path),"%s/postfit-%05u.json",root,id);void *f=fopen(path,"w");if(!f)return;
        fprintf(f,"{\"tag\":\"%s\",\"index\":%u,\"items\":",tag,id);write_detections(f,vector,(const U *)0);
        fprintf(f,"}\n");fclose(f);return;
    }
    if(tensor_mode==11 || tensor_mode==12) {
        const U *members=(const U *)regs[2];U n=(members[1]-members[0])/4;
        if(n>10000 || regs[1]>10000)return;
        I id=__atomic_fetch_add(&sequence,1,__ATOMIC_RELAXED);if(id>=TRACE_LIMIT)return;
        const U *stack=(const U *)((const B *)regs+0x320);
        returns[id].sp=(U)stack;returns[id].lr=regs[30];
        if(tensor_mode==11) {
            returns[id].output=regs[5];returns[id].groups=regs[6];
            returns[id].outputs[0]=regs[7];for(U i=0;i<3;i++)returns[id].outputs[i+1]=stack[i];
        } else {
            returns[id].output=regs[6];returns[id].outputs[0]=regs[7];
            for(U i=0;i<6;i++)returns[id].outputs[i+1]=stack[i];
        }
        __atomic_store_n(&returns[id].active,1,__ATOMIC_RELEASE);regs[30]=(U)&trace_exit;
        char path[1200];snprintf(path,sizeof(path),"%s/fit-%05u.json",root,id);void *f=fopen(path,"w");if(!f)return;
        fprintf(f,"{\"tag\":\"%s\",\"index\":%u,\"members\":",tag,id);write_int_vector(f,members);
        fprintf(f,",\"float_args\":[");for(U i=0;i<(tensor_mode==11 ? 3:4);i++){if(i)fprintf(f,",");write_float(f,*(const float *)((const B *)regs+0x100+i*16));}
        fprintf(f,"],\"integer_args\":[%u,%u],\"boxes\":[",(I)regs[tensor_mode==11 ? 3:4],(I)regs[tensor_mode==11 ? 4:5]);
        for(U i=0;i<n;i++) {
            int member=((const int *)members[0])[i];if(member<0 || (U)member>=regs[1])continue;
            const B *b=(const B *)(regs[0]+(U)member*56);
            fprintf(f,"%s[%d,%d,%d,%d,%d,%.9g]",i ? ",":"",member,*(const int *)(b+0x20),*(const int *)(b+0x24),*(const int *)(b+0x28),*(const int *)(b+0x2c),(double)*(const float *)(b+0x30));
        }
        fprintf(f,"]");
        if(tensor_mode==12) {
            fprintf(f,",\"line\":[");for(U i=0;i<3;i++){if(i)fprintf(f,",");write_float(f,((const float *)(regs[3]+0x14))[i]);}fprintf(f,"]");
        }
        fprintf(f,"}\n");fclose(f);return;
    }
    if(tensor_mode==10) {
        if(regs[1]>10000)return;
        I id=__atomic_fetch_add(&sequence,1,__ATOMIC_RELAXED);if(id>=TRACE_LIMIT)return;
        returns[id].sp=(U)((const B *)regs+0x320);returns[id].lr=regs[30];returns[id].output=regs[6];
        __atomic_store_n(&returns[id].active,1,__ATOMIC_RELEASE);regs[30]=(U)&trace_exit;
        char path[1200];snprintf(path,sizeof(path),"%s/textflow-%05u.json",root,id);void *f=fopen(path,"w");if(!f)return;
        fprintf(f,"{\"tag\":\"%s\",\"index\":%u,\"count\":%lu,\"width\":%u,\"height\":%u,\"boxes\":[",tag,id,regs[1],(I)regs[4],(I)regs[5]);
        for(U i=0;i<regs[1];i++) {
            const B *b=(const B *)(regs[0]+i*56);
            fprintf(f,"%s[%d,%d,%d,%d,%.9g]",i ? ",":"",*(const int *)(b+0x20),*(const int *)(b+0x24),*(const int *)(b+0x28),*(const int *)(b+0x2c),(double)*(const float *)(b+0x30));
        }
        fprintf(f,"],\"scores\":");write_float_vector(f,(const U *)regs[2]);fprintf(f,"}\n");fclose(f);return;
    }
    if(tensor_mode==8 || tensor_mode==9) {
        const U *members=(const U *)regs[2];
        U n=(members[1]-members[0])/4;if(n>10000)return;
        I id=__atomic_fetch_add(&sequence,1,__ATOMIC_RELAXED);if(id>=TRACE_LIMIT)return;
        returns[id].sp=(U)((const B *)regs+0x320);returns[id].lr=regs[30];
        returns[id].output=tensor_mode==8 ? regs[5]:regs[0];
        returns[id].peaks[0]=regs[30]-library_base+0x100000;
        __atomic_store_n(&returns[id].active,1,__ATOMIC_RELEASE);regs[30]=(U)&trace_exit;
        char path[1200];snprintf(path,sizeof(path),"%s/textflow-%05u.json",root,id);void *f=fopen(path,"w");if(!f)return;
        fprintf(f,"{\"tag\":\"%s\",\"index\":%u,\"caller\":%lu,\"members\":",tag,id,returns[id].peaks[0]);write_int_vector(f,members);
        if(tensor_mode==8) {
            U ids[2]={regs[0],regs[0]+regs[1]*4};fprintf(f,",\"ids\":");write_int_vector(f,ids);
            fprintf(f,",\"count\":%u,\"limit\":%u",(I)regs[3],(I)regs[4]);
            if(returns[id].peaks[0]==0x5e1f4c) {
                const B *sp=(const B *)regs+0x320;
                const U *unary=(const U *)(sp+0x1b0),*pairs=(const U *)(sp+0x168),*order=(const U *)(sp+0x1c8),*clusters=(const U *)(sp+0x1e0);
                U count=(unary[1]-unary[0])/4;
                if(count<=10000 && (pairs[1]-pairs[0])/48==count && (order[1]-order[0])/8==count && (clusters[1]-clusters[0])/72==count) {
                    fprintf(f,",\"unary\":");write_float_vector(f,unary);
                    fprintf(f,",\"entry\":");write_float_vector(f,(const U *)(sp+0x198));
                    fprintf(f,",\"exit\":");write_float_vector(f,(const U *)(sp+0x180));
                    fprintf(f,",\"order\":[");for(U i=0;i<count;i++)fprintf(f,"%s%d",i ? ",":"",*(const int *)(order[0]+i*8+4));
                    fprintf(f,"],\"clusters\":[");for(U i=0;i<count;i++){if(i)fprintf(f,",");write_int_vector(f,(const U *)(clusters[0]+i*72));}
                    fprintf(f,"],\"pairs\":[");
                    for(U i=0;i<count;i++) {
                        const U *v=(const U *)(pairs[0]+i*48);const B *data=(const B *)(v+1);if(v[0]&1)data=(const B *)v[1];
                        U size=v[0]>>1;fprintf(f,"%s[",i ? ",":"");
                        if(size<=10000)for(U j=0;j<size;j++)fprintf(f,"%s[%d,%.9g]",j ? ",":"",*(const int *)(data+j*8),(double)*(const float *)(data+j*8+4));
                        fprintf(f,"]");
                    }
                    fprintf(f,"]");
                }
            }
        } else {
            const U *boxes=(const U *)regs[3],*scores=(const U *)regs[4];
            U count=(boxes[1]-boxes[0])/56;if(count>10000){fclose(f);return;}
            fprintf(f,",\"rotated\":%u,\"boxes\":[",(I)regs[1]);
            for(U i=0;i<count;i++) {
                const B *b=(const B *)(boxes[0]+i*56);
                fprintf(f,"%s[%d,%d,%d,%d,%.9g]",i ? ",":"",*(const int *)(b+0x20),*(const int *)(b+0x24),*(const int *)(b+0x28),*(const int *)(b+0x2c),(double)*(const float *)(b+0x30));
            }
            fprintf(f,"],\"scores\":[");count=(scores[1]-scores[0])/4;
            if(count<=10000)for(U i=0;i<count;i++)fprintf(f,"%s%.9g",i ? ",":"",(double)((const float *)scores[0])[i]);
            fprintf(f,"]");
        }
        fprintf(f,"}\n");fclose(f);return;
    }
    if(tensor_mode==7) {
        const U *stack=(const U *)((const B *)regs+0x320);const B *config=(const B *)regs[2];int bins=*(const int *)(config+0x110);
        if(bins<1 || bins>360)return;
        I id=__atomic_fetch_add(&sequence,1,__ATOMIC_RELAXED);if(id>=TRACE_LIMIT)return;
        returns[id].sp=(U)stack;returns[id].lr=regs[30];for(U i=0;i<3;i++)returns[id].peaks[i]=stack[i+1];
        __atomic_store_n(&returns[id].active,1,__ATOMIC_RELEASE);regs[30]=(U)&trace_exit;
        char path[1200];snprintf(path,sizeof(path),"%s/hough-%05u.json",root,id);void *f=fopen(path,"w");if(!f)return;
        const B *box=(const B *)regs[0];const U *state=(const U *)regs[6];
        fprintf(f,"{\"tag\":\"%s\",\"index\":%u,\"proposal\":%d,\"rho_bins\":%d,\"angle_bins\":%d,\"angle_min\":%d,\"angle_max\":%d,\"min_votes\":%.9g,\"delta\":%d,\"state_words\":[%lu,%lu],\"box\":[%d,%d,%d,%d,%.9g],\"table\":[",tag,id,(int)regs[1],(int)regs[3],bins,*(const int *)(config+0x7c),*(const int *)(config+0x80),(double)*(const float *)(config+0x11c),(int)stack[4],state[0],state[1],*(const int *)(box+0x20),*(const int *)(box+0x24),*(const int *)(box+0x28),*(const int *)(box+0x2c),(double)*(const float *)(box+0x30));
        for(int i=0;i<bins*3;i++)fprintf(f,"%s%.9g",i ? ",":"",(double)((const float *)regs[4])[i]);
        fprintf(f,"]}\n");fclose(f);return;
    }
    if (tensor_mode == 5) {
        const U *boxes=(const U *)regs[1],*scores=(const U *)regs[2];U n=(boxes[1]-boxes[0])/56;
        if(n>10000 || (scores[1]-scores[0])/4!=n)return;
        I id=__atomic_fetch_add(&sequence,1,__ATOMIC_RELAXED);if(id>=TRACE_LIMIT)return;
        returns[id].sp=(U)((const B *)regs+0x320);returns[id].lr=regs[30];returns[id].output=regs[4];returns[id].groups=regs[3];__atomic_store_n(&returns[id].active,1,__ATOMIC_RELEASE);regs[30]=(U)&trace_exit;
        char path[1200];snprintf(path,sizeof(path),"%s/group-%05u.json",root,id);void *f=fopen(path,"w");if(!f)return;
        fprintf(f,"{\"tag\":\"%s\",\"index\":%u,\"width\":%lu,\"height\":%lu,\"config_words_offset_0x70\":[",tag,id,regs[5]&0xffffffff,regs[6]&0xffffffff);
        for(U i=0x70;i<0x1b4;i+=4)fprintf(f,"%s%u",i==0x70 ? "":",",*(const I *)(regs[0]+i));
        fprintf(f,"],\"boxes\":[");
        for(U i=0;i<n;i++) {
            const B *box=(const B *)(boxes[0]+i*56);
            fprintf(f,"%s[%d,%d,%d,%d,%.9g]",i ? ",":"",*(const int *)(box+0x20),*(const int *)(box+0x24),*(const int *)(box+0x28),*(const int *)(box+0x2c),(double)*(const float *)(box+0x30));
        }
        fprintf(f,"],\"scores\":[");for(U i=0;i<n;i++)fprintf(f,"%s%.9g",i ? ",":"",(double)((const float *)scores[0])[i]);
        fprintf(f,"]}\n");fclose(f);return;
    }
    if (tensor_mode == 4) {
        I id=__atomic_fetch_add(&sequence,1,__ATOMIC_RELAXED);if(id>=TRACE_LIMIT)return;
        returns[id].sp=(U)((const B *)regs+0x320);returns[id].lr=regs[30];returns[id].output=regs[3];__atomic_store_n(&returns[id].active,1,__ATOMIC_RELEASE);regs[30]=(U)&trace_exit;
        char path[1200];snprintf(path,sizeof(path),"%s/suppress-%05u.json",root,id);void *f=fopen(path,"w");if(!f)return;
        const B *config=(const B *)regs[0];
        fprintf(f,"{\"tag\":\"%s\",\"index\":%u,\"coverage_threshold\":%.9g,\"iou_threshold\":%.9g,\"disabled\":%u,\"items\":",tag,id,(double)*(const float *)((const B *)regs+0x100),(double)*(const float *)(config+0x14c),config[0x89]);
        write_detections(f,(const U *)regs[1],(const U *)regs[2]);fprintf(f,"}\n");fclose(f);return;
    }
    if (tensor_mode == 3) {
        const int *dims=(const int *)regs[1];if(!dims)return;
        U size=1;for(U i=0;i<4;i++){if(dims[i]<1 || dims[i]>16384)return;size*=dims[i];}
        if(size>4194304 || regs[4]>64 || regs[6]>64)return;
        I id=__atomic_fetch_add(&sequence,1,__ATOMIC_RELAXED);if(id>=TRACE_LIMIT)return;
        const U *original_stack=(const U *)((const B *)regs+0x320);
        returns[id].sp=(U)original_stack;returns[id].lr=regs[30];returns[id].output=original_stack[5];__atomic_store_n(&returns[id].active,1,__ATOMIC_RELEASE);
        regs[30]=(U)&trace_exit;
        char path[1200];snprintf(path,sizeof(path),"%s/decoder-%05u.json",root,id);void *f=fopen(path,"w");if(!f)return;
        fprintf(f,"{\"tag\":\"%s\",\"index\":%u,\"head_dims_strides\":[",tag,id);
        for(U i=0;i<8;i++)fprintf(f,"%s%d",i ? ",":"",dims[i]);
        fprintf(f,"],\"float_args\":[");for(U i=0;i<4;i++)fprintf(f,"%s%.9g",i ? ",":"",(double)*(const float *)((const B *)regs+0x100+i*16));
        fprintf(f,"],\"integer_args\":[%lu,%lu],\"anchor_widths\":[",regs[2],regs[7]);
        for(U i=0;i<regs[4];i++)fprintf(f,"%s%.9g",i ? ",":"",(double)((const float *)regs[3])[i]);
        fprintf(f,"],\"anchor_heights\":[");for(U i=0;i<regs[6];i++)fprintf(f,"%s%.9g",i ? ",":"",(double)((const float *)regs[5])[i]);
        const U *stack=(const U *)((const B *)regs+0x320);
        fprintf(f,"],\"stack_args\":[");for(U i=0;i<5;i++)fprintf(f,"%s%lu",i ? ",":"",i<4 ? stack[i]&255 : stack[i]&0xffffffff);
        fprintf(f,"]}\n");fclose(f);
        snprintf(path,sizeof(path),"%s/decoder-%05u.bin",root,id);f=fopen(path,"wb");
        if(f){fwrite((void *)regs[0],4,size,f);fclose(f);}return;
    }
    if (tensor_mode == 2) {
        const U *vector=(const U *)regs[1];
        if(!vector || vector[1]-vector[0]!=80)return;
        const B *tensor=(const B *)vector[0];
        const U *shape=(const U *)(tensor+0x30);U rank=(shape[1]-shape[0])/4;
        if(!rank || rank>8)return;
        const int *dims=(const int *)shape[0];U size=1;
        for(U i=0;i<rank;i++){if(dims[i]<1 || dims[i]>16384)return;size*=dims[i];}
        int dtype=*(const int *)(tensor+0x28);if(dtype!=2 && dtype!=0)return;
        U bytes=size*(dtype==0 ? 4:1);if(bytes>16777216)return;
        I id=__atomic_fetch_add(&sequence,1,__ATOMIC_RELAXED);if(id>=TRACE_LIMIT)return;
        char path[1200];snprintf(path,sizeof(path),"%s/detector-%05u.json",root,id);
        void *f=fopen(path,"w");if(!f)return;
        fprintf(f,"{\"tag\":\"%s\",\"index\":%u,\"dtype\":%d,\"bytes\":%lu,\"shape\":[",tag,id,dtype,bytes);
        for(U i=0;i<rank;i++)fprintf(f,"%s%d",i ? ",":"",dims[i]);
        fprintf(f,"],\"scale_bias\":[");const U *bias=(const U *)(regs[0]+0x228);U count=(bias[1]-bias[0])/8;
        if(count<=64)for(U i=0;i<count*2;i++)fprintf(f,"%s%.9g",i ? ",":"",(double)((const float *)bias[0])[i]);
        fprintf(f,"]}\n");fclose(f);
        snprintf(path,sizeof(path),"%s/detector-%05u.bin",root,id);f=fopen(path,"wb");
        if(f){fwrite(*(void *const *)(tensor+0x18),1,bytes,f);fclose(f);}return;
    }
    if (tensor_mode == 1) {
        U n=regs[23];
        if(!n || n>10000 || !regs[20])return;
        const U *edges=(const U *)regs[20];U e=(edges[1]-edges[0])/32;
        if(e>100000)return;
        I id=__atomic_fetch_add(&sequence,1,__ATOMIC_RELAXED);if(id>=TRACE_LIMIT)return;
        char path[1200];snprintf(path,sizeof(path),"%s/tensors-%05u.json",root,id);
        void *f=fopen(path,"w");if(!f)return;
        fprintf(f,"{\"tag\":\"%s\",\"index\":%u,\"count\":%lu,\"features\":[",tag,id,n);
        const float *data=*(const float **)regs[5];
        for(U i=0;i<n*30;i++)fprintf(f,"%s%.9g",i ? ",":"",(double)data[i]);
        fprintf(f,"],\"source\":[");const long *src=*(const long **)regs[6];
        for(U i=0;i<e;i++)fprintf(f,"%s%ld",i ? ",":"",src[i]);
        fprintf(f,"],\"destination\":[");const long *dst=*(const long **)regs[7];
        for(U i=0;i<e;i++)fprintf(f,"%s%ld",i ? ",":"",dst[i]);
        fprintf(f,"]}\n");fclose(f);return;
    }
    U n = regs[1], extra_n = regs[5];
    if (n == 0 || n > 10000 || !regs[0]) return;
    I id = __atomic_fetch_add(&sequence, 1, __ATOMIC_RELAXED);
    if (id >= TRACE_LIMIT) return;
    char path[1200];
    snprintf(path, sizeof(path), "%s/trace-%05u.json", root, id);
    void *f = fopen(path, "w");
    if (!f) return;
    float norm = *(const float *)((const B *)regs + 0x100);
    fprintf(f, "{\"tag\":\"%s\",\"index\":%u,\"scale\":%.9g,\"count\":%lu,", tag, id, (double)norm, n);
    fprintf(f, "\"feature_name\":\"%.*s\",\"boxes\":[", regs[3] < 64 ? (int)regs[3] : 0, (const char *)regs[2]);
    for (U i=0;i<n;i++) {
        const float *b = (const float *)(regs[0] + i*40);
        fprintf(f, "%s[%.9g,%.9g,%.9g,%.9g,%.9g]", i ? "," : "", (double)b[0],(double)b[1],(double)b[2],(double)b[3],(double)b[4]);
    }
    fprintf(f, "],\"extra\":[");
    if (extra_n == n && regs[4]) for (U i=0;i<n;i++) {
        const U *v=(const U *)(regs[4]+i*24);
        U len=(v[1]-v[0])/4;
        fprintf(f,"%s[",i ? ",":"");
        if (len<=32) for(U j=0;j<len;j++)fprintf(f,"%s%.9g",j ? ",":"",(double)((const float *)v[0])[j]);
        fprintf(f,"]");
    }
    fprintf(f,"],\"edges\":[");
    if(regs[6]) {
        const U *v=(const U *)regs[6];U len=(v[1]-v[0])/32;
        if(len<=100000)for(U i=0;i<len;i++) {
            const int *e=(const int *)(v[0]+i*32);
            fprintf(f,"%s[%d,%d]",i ? ",":"",e[0],e[1]);
        }
    }
    fprintf(f,"]}\n");fclose(f);
}

__attribute__((visibility("hidden"), noinline)) void trace_after(U *regs) {
    U sp=(U)((const B *)regs+0x320);I observed=__atomic_load_n(&sequence,__ATOMIC_RELAXED);U limit=observed<TRACE_LIMIT ? observed:TRACE_LIMIT;
    for(U k=limit;k>0;k--) {
        U id=k-1;if(!__atomic_load_n(&returns[id].active,__ATOMIC_ACQUIRE) || returns[id].sp!=sp)continue;
        regs[30]=returns[id].lr;__atomic_store_n(&returns[id].active,0,__ATOMIC_RELEASE);
        if(tensor_mode==14) {
            char path[1200];snprintf(path,sizeof(path),"%s/piecewise-out-%05u.json",root,(I)id);void *f=fopen(path,"w");if(!f)return;
            fprintf(f,"{\"index\":%lu,\"groups\":",id);write_groups(f,(const U *)returns[id].output);
            fprintf(f,",\"angles\":");write_float_vector(f,(const U *)returns[id].outputs[0]);
            const U *normals=(const U *)returns[id].outputs[1];U n=(normals[1]-normals[0])/36;
            fprintf(f,",\"line_records\":[");if(n<=10000)for(U i=0;i<n;i++) {
                if(i)fprintf(f,",");fprintf(f,"[");for(U j=0;j<9;j++){if(j)fprintf(f,",");write_float(f,((const float *)normals[0])[i*9+j]);}fprintf(f,"]");
            }
            fprintf(f,"]}\n");fclose(f);return;
        }
        if(tensor_mode==13) {
            char path[1200];snprintf(path,sizeof(path),"%s/postfit-out-%05u.json",root,(I)id);void *f=fopen(path,"w");if(!f)return;
            U order[2]={returns[id].output,returns[id].groups};
            fprintf(f,"{\"index\":%lu,\"order\":",id);write_int_vector(f,order);fprintf(f,"}\n");fclose(f);return;
        }
        if(tensor_mode==11 || tensor_mode==12) {
            char path[1200];snprintf(path,sizeof(path),"%s/fit-out-%05u.json",root,(I)id);void *f=fopen(path,"w");if(!f)return;
            fprintf(f,"{\"index\":%lu",id);
            if(tensor_mode==11) {
                fprintf(f,",\"inliers\":");write_int_vector(f,(const U *)returns[id].output);
                fprintf(f,",\"outliers\":");write_int_vector(f,(const U *)returns[id].groups);
                fprintf(f,",\"angle\":");write_float(f,*(const float *)returns[id].outputs[0]);
                fprintf(f,",\"intercept\":");write_float(f,*(const float *)returns[id].outputs[1]);
                fprintf(f,",\"line\":[");for(U i=0;i<3;i++){if(i)fprintf(f,",");write_float(f,((const float *)(returns[id].outputs[2]+0x14))[i]);}
                fprintf(f,"],\"average_height\":");write_float(f,*(const float *)returns[id].outputs[3]);
            } else {
                U one[2]={returns[id].output,returns[id].output+0x118};fprintf(f,",\"items\":");write_detections(f,one,(const U *)0);
                fprintf(f,",\"statistics\":[");for(U i=0;i<7;i++){if(i)fprintf(f,",");write_float(f,*(const float *)returns[id].outputs[i]);}fprintf(f,"]");
            }
            fprintf(f,"}\n");fclose(f);return;
        }
        if(tensor_mode==8 || tensor_mode==9 || tensor_mode==10) {
            char path[1200];snprintf(path,sizeof(path),"%s/textflow-out-%05u.json",root,(I)id);void *f=fopen(path,"w");if(!f)return;
            fprintf(f,"{\"index\":%lu",id);
            if(tensor_mode==8 || tensor_mode==10) {
                fprintf(f,",\"success\":%lu,\"groups\":",regs[0]&255);write_groups(f,(const U *)returns[id].output);
            } else {
                const B *c=(const B *)returns[id].output;
                fprintf(f,",\"members\":");write_int_vector(f,(const U *)c);
                fprintf(f,",\"endpoints\":[%.9g,%.9g,%.9g,%.9g],\"extreme_ids\":[%d,%d,%d],\"height\":%.9g,\"angle\":%.9g,\"max_score\":%.9g,\"min_score\":%.9g",(double)*(const float *)(c+24),(double)*(const float *)(c+28),(double)*(const float *)(c+32),(double)*(const float *)(c+36),*(const int *)(c+40),*(const int *)(c+44),*(const int *)(c+48),(double)*(const float *)(c+52),(double)*(const float *)(c+56),(double)*(const float *)(c+60),(double)*(const float *)(c+64));
            }
            fprintf(f,"}\n");fclose(f);return;
        }
        if(tensor_mode==7) {
            char path[1200];snprintf(path,sizeof(path),"%s/hough-out-%05u.json",root,(I)id);void *f=fopen(path,"w");if(!f)return;
            fprintf(f,"{\"index\":%lu,\"peak\":[%d,%d,%d]}\n",id,*(const int *)returns[id].peaks[0],*(const int *)returns[id].peaks[1],*(const int *)returns[id].peaks[2]);fclose(f);return;
        }
        if(tensor_mode==4 || tensor_mode==5) {
            char path[1200];snprintf(path,sizeof(path),"%s/kept-%05u.json",root,(I)id);void *f=fopen(path,"w");if(!f)return;
            fprintf(f,"{\"index\":%lu,\"items\":",id);write_detections(f,(const U *)returns[id].output,(const U *)0);
            if(tensor_mode==5) {
                const U *groups=(const U *)returns[id].groups;U count=(groups[1]-groups[0])/24;
                fprintf(f,",\"groups\":[");if(count<=10000)for(U i=0;i<count;i++) {
                    const U *g=(const U *)(groups[0]+i*24);U n=(g[1]-g[0])/4;fprintf(f,"%s[",i ? ",":"");
                    if(n<=10000)for(U j=0;j<n;j++)fprintf(f,"%s%d",j ? ",":"",((const int *)g[0])[j]);fprintf(f,"]");
                }
                fprintf(f,"]");
            }
            fprintf(f,"}\n");fclose(f);return;
        }
        const U *vector=(const U *)returns[id].output;U count=(vector[1]-vector[0])/56;
        if(count>16)return;
        char path[1200];snprintf(path,sizeof(path),"%s/proposals-%05u.json",root,(I)id);void *f=fopen(path,"w");if(!f)return;
        fprintf(f,"{\"index\":%lu,\"tensors\":[",id);
        for(U i=0;i<count;i++) {
            const B *t=(const B *)(vector[0]+56*i);const U *shape=(const U *)(t+0x18);U rank=(shape[1]-shape[0])/4;
            fprintf(f,"%s{\"shape\":[",i ? ",":"");U size=1;const int *dims=(const int *)shape[0];
            if(rank>8){fclose(f);return;}
            for(U j=0;j<rank;j++){fprintf(f,"%s%d",j ? ",":"",dims[j]);if(dims[j]<0){fclose(f);return;}size*=dims[j];}
            fprintf(f,"],\"data\":[");if(size>4194304){fclose(f);return;}const void *data=*(void *const *)t;
            for(U j=0;j<size;j++) {
                if(i==0)fprintf(f,"%s%d",j ? ",":"",((const int *)data)[j]);
                else fprintf(f,"%s%.9g",j ? ",":"",(double)((const float *)data)[j]);
            }
            fprintf(f,"]}");
        }
        fprintf(f,"]}\n");fclose(f);return;
    }
}

/* Generated register save/restore body is included by build_native_trace.py. */
#include "native_trace_entry.inc"

static int locate(struct Info *info, U size, void *unused) {
    if(info->name && strstr(info->name,"libmlkit_google_ocr_pipeline.so")) {
        library_base=info->addr;return 1;
    }
    return 0;
}

static void *message(void *env,const char *s) {
    void **table=*(void ***)env;
    return ((void *(*)(void *,const char *))table[167])(env,s); /* JNI NewStringUTF */
}
static const char *chars(void *env,void *s) {
    return ((const char *(*)(void *,void *,B *))(*(void ***)env)[169])(env,s,(B *)0);
}
static void release(void *env,void *s,const char *p) {
    ((void (*)(void *,void *,const char *))(*(void ***)env)[170])(env,s,p);
}

static const char *probe_gray(void) {
    enum { N=4104 };B rgb[N*3],gray[N];I state=12345;
    for(U i=0;i<N*3;i++){state=state*1664525+1013904223;rgb[i]=(B)(state>>24);}
    const B primaries[24]={255,0,0,0,255,0,0,0,255,255,255,255,0,0,0,1,1,1,127,127,127,254,254,254};
    memcpy(rgb,primaries,24);
    int (*convert)(const B *,int,B *,int,int,int)=(void *)(library_base+0x8cc7b8);
    if(convert(rgb,N*3,gray,N,N,1)!=0)return "Native grayscale probe failed";
    char path[1200];snprintf(path,sizeof(path),"%s/gray-probe.json",root);void *f=fopen(path,"w");if(!f)return "Cannot save grayscale probe";
    fprintf(f,"{\"samples\":[");
    for(U i=0;i<N;i++)fprintf(f,"%s[%u,%u,%u,%u]",i ? ",":"",rgb[i*3],rgb[i*3+1],rgb[i*3+2],gray[i]);
    fprintf(f,"]}\n");fclose(f);return "installed";
}

__attribute__((visibility("default"))) void *Java_com_szdict_ocrbaseline_NativeTrace_install(void *env,void *obj,void *directory,int mode) {
    if(g_trampoline)return message(env,"already installed");
    const char *s=chars(env,directory);snprintf(root,sizeof(root),"%s",s);release(env,directory,s);
    dl_iterate_phdr(locate,(void *)0);
    if(!library_base)return message(env,"ML Kit native library has not loaded");
    if(mode==6)return message(env,probe_gray());
    if(mode<0 || mode>14)return message(env,"Unsupported trace mode");
    tensor_mode=(B)mode;sequence=0;
    target=library_base+(mode==14 ? 0x52f770 : mode==13 ? 0x4ebf9c : mode==12 ? 0x5317d8 : mode==11 ? 0x52e7d0 : mode==10 ? 0x4dd970 : mode==9 ? 0x4e5e10 : mode==8 ? 0x4e5590 : mode==7 ? 0x4e49f8 : mode==5 ? 0x4daa90 : mode==4 ? 0x4d15f0 : mode==3 ? 0x53b930 : mode==2 ? 0x534d68 : mode==1 ? 0x430c50 : 0x42fd50);
    const B geometry_prologue[]={0xec,0x0f,0x17,0xfc,0xeb,0x2b,0x01,0x6d,0xe9,0x23,0x02,0x6d,0xfd,0x7b,0x03,0xa9};
    const B tensor_prologue[]={0xfe,0x57,0xbe,0xa9,0xf4,0x4f,0x01,0xa9,0xe1,0x03,0x05,0xaa,0xf3,0x03,0x07,0xaa};
    const B detector_prologue[]={0xfd,0x7b,0xba,0xa9,0xfc,0x6f,0x01,0xa9,0xfa,0x67,0x02,0xa9,0xf8,0x5f,0x03,0xa9};
    const B decoder_prologue[]={0xef,0x3b,0xb6,0x6d,0xed,0x33,0x01,0x6d,0xeb,0x2b,0x02,0x6d,0xe9,0x23,0x03,0x6d};
    const B suppression_prologue[]={0xff,0x43,0x06,0xd1,0xec,0x83,0x00,0xfd,0xeb,0x2b,0x11,0x6d,0xe9,0x23,0x12,0x6d};
    const B components_prologue[]={0xff,0xc3,0x03,0xd1,0xfd,0x7b,0x09,0xa9,0xfc,0x6f,0x0a,0xa9,0xfa,0x67,0x0b,0xa9};
    const B cluster_prologue[]={0xff,0x83,0x03,0xd1,0xee,0x23,0x00,0xfd,0xed,0x33,0x05,0x6d,0xeb,0x2b,0x06,0x6d};
    const B ransac_prologue[]={0xff,0xc3,0x06,0xd1,0xef,0x3b,0x11,0x6d,0xed,0x33,0x12,0x6d,0xeb,0x2b,0x13,0x6d};
    const B sort_prologue[]={0xff,0x03,0x02,0xd1,0xfd,0x7b,0x02,0xa9,0xfc,0x6f,0x03,0xa9,0xfa,0x67,0x04,0xa9};
    const B piecewise_prologue[]={0xff,0xc3,0x07,0xd1,0xef,0x3b,0x15,0x6d,0xed,0x33,0x16,0x6d,0xeb,0x2b,0x17,0x6d};
    const B *expected=mode==14 ? piecewise_prologue : mode==13 ? sort_prologue : mode==11 ? ransac_prologue : mode==9 ? cluster_prologue : mode==8 ? components_prologue : (mode==12 || mode==10 || mode==7 || mode==5) ? decoder_prologue : mode==4 ? suppression_prologue : mode==3 ? decoder_prologue : mode==2 ? detector_prologue : mode==1 ? tensor_prologue : geometry_prologue;
    if(memcmp((void *)target,expected,16))return message(env,"Unexpected native prologue; refusing to patch");
    U pagesize=(U)getpagesize();
    B *tramp=(B *)mmap((void *)0,pagesize,3,0x22,-1,0);
    if((long)tramp==-1)return message(env,"Cannot allocate trampoline");
    memcpy(original,(void *)target,16);memcpy(tramp,original,16);
    *(I *)(tramp+16)=0x58000050; /* ldr x16, #8 */
    *(I *)(tramp+20)=0xd61f0200; /* br x16 */
    *(U *)(tramp+24)=target+16;flush(tramp,32);
    if(mprotect(tramp,pagesize,5)){munmap(tramp,pagesize);return message(env,"Cannot make trampoline executable");}
    U page=target & ~(pagesize-1);
    if(mprotect((void *)page,pagesize,7)){munmap(tramp,pagesize);return message(env,"Cannot patch native code page");}
    g_trampoline=tramp;
    I *code=(I *)target;code[0]=0x58000050;code[1]=0xd61f0200;*(U *)(target+8)=(U)&trace_entry;
    flush((void *)target,16);mprotect((void *)page,pagesize,5);
    return message(env,"installed");
}

__attribute__((visibility("default"))) void Java_com_szdict_ocrbaseline_NativeTrace_setTag(void *env,void *obj,void *value) {
    const char *s=chars(env,value);snprintf(tag,sizeof(tag),"%s",s);release(env,value,s);
}

__attribute__((visibility("default"))) void Java_com_szdict_ocrbaseline_NativeTrace_uninstall(void *env,void *obj) {
    if(!g_trampoline)return;
    U pagesize=(U)getpagesize(),page=target & ~(pagesize-1);
    if(!mprotect((void *)page,pagesize,7)) {
        memcpy((void *)target,original,16);flush((void *)target,16);mprotect((void *)page,pagesize,5);
        /* Keep the tiny trampoline alive until the test process exits. */
        g_trampoline=(void *)0;
    }
}
